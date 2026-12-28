package app.relay;

import static app.relay.Store.*;

import java.time.*;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/calendar")
@Transactional
class Schedule {
  private static final long EARLIEST = Instant.parse("0001-01-01T00:00:00Z").toEpochMilli();
  private static final long LATEST = Instant.parse("9999-12-31T23:59:59.999Z").toEpochMilli();

  // The actor is a bound parameter and the other account is alias 'peer'.
  private static final String CONTACT =
      """
      peer.deletion=0 and not peer.deleted and peer.suspended_until<=?
      and exists (select 1 from links l where l.state='connected'
        and ((l.a=? and l.b=peer.handle) or (l.b=? and l.a=peer.handle)))
      and not exists (select 1 from blocks b where
        (b.holder=? and b.peer=peer.handle) or (b.peer=? and b.holder=peer.handle))
      """;
  private static final String VISIBLE_INVITATION =
      """
      mine.handle=? and mine.response in ('pending','ignored') and
      """
          + CONTACT;

  private final Store s;
  private final Set<LocalDate> holidays = new TreeSet<>();

  Schedule(Store s, @Value("${relay.holidays:}") String configured) {
    this.s = s;
    var dates = Pattern.compile("\\b\\d{4}-\\d{2}-\\d{2}\\b").matcher(configured);
    while (dates.find()) holidays.add(LocalDate.parse(dates.group()));
  }

  record Participant(String handle, String display_name, String avatar, String response) {}

  record Event(
      String id,
      String kind,
      String title,
      String description,
      String location,
      long start,
      long end,
      int alertMinutes,
      String organizer,
      List<Participant> participants) {}

  record Input(
      String kind,
      String title,
      String description,
      String location,
      Long start,
      Long end,
      Integer alertMinutes,
      List<String> participants) {}

  private static ZoneId zone(String input) {
    check(input != null, "Choose a valid time zone.");
    try {
      return ZoneId.of(input);
    } catch (DateTimeException ex) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Choose a valid time zone.");
    }
  }

  private static LocalDate date(String input) {
    try {
      check(input.matches("\\d{4}-\\d{2}-\\d{2}"), "Choose a valid date.");
      return LocalDate.parse(input);
    } catch (DateTimeException ex) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Choose a valid date.");
    }
  }

  private static long midnight(LocalDate day, ZoneId zone) {
    return day.atStartOfDay(zone).toInstant().toEpochMilli();
  }

  private static void validateTime(Long start, Long end) {
    check(
        start != null
            && end != null
            && start >= EARLIEST
            && end <= LATEST
            && end > start
            && end - start <= 366 * DAY,
        "Choose a time range of up to 366 days.");
  }

  private static String placeholders(Collection<?> values) {
    return String.join(",", Collections.nCopies(values.size(), "?"));
  }

  private void requireContacts(String me, Collection<String> handles) {
    if (handles.isEmpty()) return;
    var args = new ArrayList<Object>(List.of(s.now(), me, me, me, me));
    args.addAll(handles);
    var contacts =
        s.strings(
            "select peer.handle from accounts peer where "
                + CONTACT
                + " and peer.handle in ("
                + placeholders(handles)
                + ")",
            args.toArray());
    check(contacts.size() == handles.size(), "Choose available contacts.");
  }

  private List<String> guests(String me, List<String> input) {
    var guests = input == null ? List.<String>of() : input;
    check(
        guests.size() <= 100
            && guests.stream().allMatch(h -> h != null && h.matches("[a-z0-9_.]{3,30}"))
            && new HashSet<>(guests).size() == guests.size()
            && !guests.contains(me),
        "Choose up to 100 different contacts.");
    return guests;
  }

  @PostMapping("/events")
  Map<String, String> create(@RequestBody Input event) {
    String me = s.me();
    check(
        event.kind != null
            && Set.of("meeting", "leave", "holiday", "activity").contains(event.kind),
        "Choose an event type.");
    validateTime(event.start, event.end);
    check(
        event.alertMinutes != null && event.alertMinutes >= 0 && event.alertMinutes <= 1440,
        "Choose an alert between 0 and 1440 minutes.");
    String title = field(event.title, 120, true).strip();
    String description = field(event.description, 2000, false).strip();
    String location = field(event.location, 160, event.kind.equals("meeting")).strip();
    var guests = guests(me, event.participants);
    check(guests.isEmpty() || event.kind.equals("meeting"), "Only meetings can have guests.");
    var participants = new ArrayList<>(guests);
    participants.add(me);
    // Lock in the same order as contact changes, then verify the relationship.
    if (!guests.isEmpty()) {
      s.strings(
          "select handle from accounts where handle in ("
              + placeholders(participants)
              + ") order by handle for update",
          participants.toArray());
      requireContacts(me, guests);
    }
    String id = UUID.randomUUID().toString();
    s.update(
        """
insert into calendar_events(id,organizer,kind,title,description,location,starts_at,ends_at,alert_minutes)
values(?,?,?,?,?,?,?,?,?)
""",
        id,
        me,
        event.kind,
        s.content.encrypt(title),
        s.content.encrypt(description),
        s.content.encrypt(location),
        event.start,
        event.end,
        event.alertMinutes);
    s.update(
        "insert into calendar_participants(event_id,handle,response) values(?,?,'accepted')",
        id,
        me);
    if (!guests.isEmpty()) {
      s.db.batchUpdate(
          "insert into calendar_participants(event_id,handle,response) values(?,?,'pending')",
          guests.stream().map(handle -> new Object[] {id, handle}).toList());
      long now = s.now();
      s.db.batchUpdate(
          "insert into posts(channel,author,request_id,body,sent_at,meeting_id)"
              + " values(?,?,?,?,?,?)",
          guests.stream()
              .map(
                  guest ->
                      new Object[] {
                        Contacts.channel(me, guest),
                        me,
                        UUID.randomUUID().toString(),
                        s.content.encrypt("Meeting invitation"),
                        now,
                        id
                      })
              .toList());
    }
    s.notifyUsers(participants.toArray(String[]::new));
    return Map.of("id", id);
  }

  private Set<String> recipients(String id) {
    return new HashSet<>(
        s.strings(
            "select handle from calendar_participants where event_id=? and response<>'rejected'",
            id));
  }

  @PostMapping("/events/{id}/cancel")
  void cancel(@PathVariable String id) {
    String me = s.me();
    s.one("select id from calendar_events where id=? and organizer=? for update", id, me);
    var affected = recipients(id);
    s.update("delete from calendar_events where id=?", id);
    s.notifyUsers(affected.toArray(String[]::new));
  }

  record Decision(String response) {}

  @PostMapping("/events/{id}/respond")
  void respond(@PathVariable String id, @RequestBody Decision decision) {
    String me = s.me();
    String response = decision.response;
    check(
        response != null && Set.of("accepted", "ignored", "rejected").contains(response),
        "Choose how to respond.");
    var invitation =
        s.one(
            """
select e.organizer from calendar_events e join calendar_participants mine on mine.event_id=e.id
where e.id=? and mine.handle=? and mine.response in ('pending','ignored')
""",
            id,
            me);
    String owner = (String) invitation.get("organizer");
    s.lockPeople(me, owner);
    requireContacts(me, List.of(owner));
    s.one("select id from calendar_events where id=? for update", id);
    check(
        s.update(
                """
                update calendar_participants set response=?
                where event_id=? and handle=? and response in ('pending','ignored')
                """,
                response,
                id,
                me)
            == 1,
        "Invitation unavailable.");
    if (response.equals("ignored")) s.notifyUsers(me);
    else {
      var affected = recipients(id);
      affected.add(me);
      s.notifyUsers(affected.toArray(String[]::new));
    }
  }

  @GetMapping("/invitations")
  List<Event> invitations() {
    String me = s.me();
    return events(me, VISIBLE_INVITATION, me, s.now(), me, me, me, me);
  }

  @GetMapping("/events/{id}")
  Event details(@PathVariable String id) {
    String me = s.me();
    var visible =
        events(
            me,
            "e.id=? and ((mine.handle=? and mine.response='accepted') or ("
                + VISIBLE_INVITATION
                + "))",
            id,
            me,
            me,
            s.now(),
            me,
            me,
            me,
            me);
    check(!visible.isEmpty(), "Meeting unavailable.");
    return visible.getFirst();
  }

  record Card(String id, String title, Long start, Long end, String location, String response) {
    static Card inactive(String response) {
      return new Card(null, null, null, null, null, response);
    }
  }

  // Resolve only the two chat partners' invitation. Fetch the full roster on opening the card.
  Map<String, Card> cards(String me, String channel, List<String> ids) {
    if (ids.isEmpty()) return Map.of();
    String[] handles = channel.split(":", 2);
    String other = me.equals(handles[0]) ? handles[1] : handles[0];
    boolean connected =
        s.exists(
            "accounts peer where peer.handle=? and " + CONTACT, other, s.now(), me, me, me, me);
    var args = new ArrayList<Object>(List.of(me, other, me, other));
    args.addAll(ids);
    var cards = new HashMap<String, Card>();
    for (var row :
        s.rows(
            """
            select e.id,e.organizer,e.title,e.starts_at,e.ends_at,e.location,p.response
            from calendar_events e join calendar_participants p on p.event_id=e.id
            where e.organizer in (?,?) and p.handle in (?,?) and p.handle<>e.organizer
            and e.id in (%s)
            """
                .formatted(placeholders(ids)),
            args.toArray())) {
      String id = (String) row.get("id");
      String response = (String) row.get("response");
      boolean organizer = me.equals(row.get("organizer"));
      if (!organizer && response.equals("rejected")) {
        cards.put(id, Card.inactive("rejected"));
      } else if (!organizer && !connected && !response.equals("accepted")) {
        cards.put(id, Card.inactive("unavailable"));
      } else {
        cards.put(
            id,
            new Card(
                id,
                s.content.decrypt((String) row.get("title")),
                (Long) row.get("starts_at"),
                (Long) row.get("ends_at"),
                s.content.decrypt((String) row.get("location")),
                organizer && response.equals("ignored") ? "pending" : response));
      }
    }
    return cards;
  }

  int invitationCount(String me) {
    return s.db.queryForObject(
        """
        select count(*) from calendar_events e join accounts peer on peer.handle=e.organizer
        join calendar_participants mine on mine.event_id=e.id
        where mine.response='pending' and
        """
            + VISIBLE_INVITATION,
        Integer.class,
        me,
        s.now(),
        me,
        me,
        me,
        me);
  }

  record Alert(String id, String title, long start) {}

  List<Alert> alerts(String me) {
    long now = s.now();
    return s.db.query(
        """
        select e.id,e.title,e.starts_at from calendar_events e
        join calendar_participants p on e.id=p.event_id
        where p.handle=? and p.response='accepted' and e.starts_at>? and e.starts_at<=?
        and e.starts_at-e.alert_minutes*60000<=? order by e.starts_at, e.id
        """,
        (rs, n) -> new Alert(rs.getString(1), s.content.decrypt(rs.getString(2)), rs.getLong(3)),
        me,
        now,
        now + DAY,
        now);
  }

  record Busy(long start, long end) {}

  @GetMapping("/availability")
  List<Busy> availability(
      @RequestParam String peer, @RequestParam String date, @RequestParam String zone) {
    String me = s.me();
    requireContacts(me, List.of(peer));
    LocalDate day = date(date);
    ZoneId local = zone(zone);
    long start = midnight(day, local), end = midnight(day.plusDays(1), local);
    if (holidays.contains(day)) return List.of(new Busy(start, end));
    var ranges = new ArrayList<Busy>();
    for (var row :
        s.rows(
            """
            select e.starts_at,e.ends_at from calendar_events e
            join calendar_participants p on e.id=p.event_id
            where p.handle=? and p.response='accepted' and e.starts_at<? and e.ends_at>?
            order by e.starts_at
            """,
            peer,
            end,
            start)) {
      long from = Math.max(start, (long) row.get("starts_at"));
      long to = Math.min(end, (long) row.get("ends_at"));
      if (!ranges.isEmpty() && ranges.getLast().end >= from) {
        var previous = ranges.removeLast();
        from = previous.start;
        to = Math.max(to, previous.end);
      }
      ranges.add(new Busy(from, to));
    }
    return ranges;
  }

  record Slot(List<String> participants, Long start, Long end, String zone) {}

  @PostMapping("/conflicts")
  List<String> conflicts(@RequestBody Slot slot) {
    String me = s.me();
    ZoneId local = zone(slot.zone);
    validateTime(slot.start, slot.end);
    check(slot.end - slot.start <= DAY, "Choose a slot of up to one day.");
    check(slot.participants != null && slot.participants.size() <= 101, "Choose participants.");
    var contacts = new ArrayList<>(slot.participants);
    contacts.remove(me);
    requireContacts(me, guests(me, contacts));
    if (slot.participants.isEmpty()) return List.of();
    for (var day : holidays)
      if (midnight(day, local) < slot.end && midnight(day.plusDays(1), local) > slot.start)
        return slot.participants;
    var args = new ArrayList<Object>(List.of(slot.end, slot.start));
    args.addAll(slot.participants);
    var busy =
        new HashSet<>(
            s.strings(
                """
                select distinct p.handle from calendar_events e
                join calendar_participants p on e.id=p.event_id
                where p.response='accepted' and e.starts_at<? and e.ends_at>?
                and p.handle in (%s)
                """
                    .formatted(placeholders(slot.participants)),
                args.toArray()));
    return slot.participants.stream().filter(busy::contains).toList();
  }

  private List<Event> events(String me, String where, Object... args) {
    var events = new LinkedHashMap<String, Event>();
    for (var row :
        s.rows(
            """
            select e.*, p.handle, p.response, a.display_name, a.avatar
            from calendar_events e join accounts peer on peer.handle=e.organizer
            join calendar_participants mine on mine.event_id=e.id
            join calendar_participants p on p.event_id=e.id
            join accounts a on a.handle=p.handle
            where %s
            order by e.starts_at, e.id, case when p.handle=e.organizer then 0 else 1 end, p.handle
            """
                .formatted(where),
            args)) {
      var event =
          events.computeIfAbsent(
              (String) row.get("id"),
              id ->
                  new Event(
                      id,
                      (String) row.get("kind"),
                      s.content.decrypt((String) row.get("title")),
                      s.content.decrypt((String) row.get("description")),
                      s.content.decrypt((String) row.get("location")),
                      (long) row.get("starts_at"),
                      (long) row.get("ends_at"),
                      (int) row.get("alert_minutes"),
                      (String) row.get("organizer"),
                      new ArrayList<>()));
      var handle = (String) row.get("handle");
      var response = (String) row.get("response");
      if (!handle.equals(me) && response.equals("ignored")) response = "pending";
      event.participants.add(
          new Participant(
              handle, (String) row.get("display_name"), (String) row.get("avatar"), response));
    }
    return new ArrayList<>(events.values());
  }

  @GetMapping
  List<Event> calendar(
      @RequestParam String from, @RequestParam String to, @RequestParam String zone) {
    String me = s.me();
    LocalDate first = date(from), after = date(to);
    check(
        first.isBefore(after) && !after.isAfter(first.plusDays(62)),
        "Choose a range of up to 62 days.");
    ZoneId local = zone(zone);
    var events =
        events(
            me,
            "mine.handle=? and mine.response='accepted' and e.starts_at<? and e.ends_at>?",
            me,
            midnight(after, local),
            midnight(first, local));
    for (var day : holidays)
      if (!day.isBefore(first) && day.isBefore(after))
        events.add(
            new Event(
                "holiday-" + day,
                "holiday",
                "Public holiday",
                "",
                "",
                midnight(day, local),
                midnight(day.plusDays(1), local),
                0,
                "",
                List.of()));
    events.sort(Comparator.comparingLong(Event::start).thenComparing(Event::id));
    return events;
  }
}
