package app.relay.calendar.application.service.impl;

import static app.relay.shared.domain.DirectChannel.channel;
import static app.relay.shared.domain.DirectChannel.first;
import static app.relay.shared.domain.Rules.DAY;
import static app.relay.shared.domain.Rules.check;
import static app.relay.shared.domain.Rules.field;

import app.relay.access.application.service.AccessService;
import app.relay.calendar.application.service.CalendarService;
import app.relay.calendar.domain.repository.CalendarRepository;
import app.relay.calendar.model.record.Alert;
import app.relay.calendar.model.record.Busy;
import app.relay.calendar.model.record.Card;
import app.relay.calendar.model.record.Decision;
import app.relay.calendar.model.record.Event;
import app.relay.calendar.model.record.Input;
import app.relay.calendar.model.record.InvitationPost;
import app.relay.calendar.model.record.MeetingWindow;
import app.relay.calendar.model.record.Participant;
import app.relay.calendar.model.record.Slot;
import app.relay.shared.domain.ConflictException;
import app.relay.updates.api.LiveUpdates;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.encrypt.TextEncryptor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class CalendarServiceImpl implements CalendarService {
  private final CalendarRepository repository;
  private final Clock clock;
  private final TextEncryptor content;
  private final LiveUpdates live;

  private static final long EARLIEST = Instant.parse("0001-01-01T00:00:00Z").toEpochMilli();
  private static final long LATEST = Instant.parse("9999-12-31T23:59:59.999Z").toEpochMilli();

  private final AccessService access;
  private final Set<LocalDate> holidays = new TreeSet<>();

  public CalendarServiceImpl(
      CalendarRepository repository,
      Clock clock,
      TextEncryptor content,
      LiveUpdates live,
      AccessService access,
      @Value("${relay.holidays:}") String configured) {
    this.repository = repository;
    this.clock = clock;
    this.content = content;
    this.live = live;
    this.access = access;
    var dates = Pattern.compile("\\b\\d{4}-\\d{2}-\\d{2}\\b").matcher(configured);
    while (dates.find()) holidays.add(LocalDate.parse(dates.group()));
  }

  private static ZoneId zone(String input) {
    check(input != null, "Choose a valid time zone.");
    try {
      return ZoneId.of(input);
    } catch (DateTimeException ex) {
      throw new ConflictException("Choose a valid time zone.");
    }
  }

  private static LocalDate date(String input) {
    try {
      check(input.matches("\\d{4}-\\d{2}-\\d{2}"), "Choose a valid date.");
      return LocalDate.parse(input);
    } catch (DateTimeException ex) {
      throw new ConflictException("Choose a valid date.");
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

  private void requireContacts(String me, Collection<String> handles) {
    if (handles.isEmpty()) return;
    var contacts = repository.availableContacts(clock.millis(), me, handles);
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

  @Override
  public Map<String, String> create(Input event) {
    String me = access.me();
    check(
        event.kind() != null
            && Set.of("meeting", "leave", "holiday", "activity").contains(event.kind()),
        "Choose an event type.");
    validateTime(event.start(), event.end());
    // Older clients sent only UTC timestamps.
    ZoneId local = zone(event.zone() == null ? "UTC" : event.zone());
    check(
        event.start() >= midnight(LocalDate.now(clock.withZone(local)), local),
        "Choose today or a later date.");
    check(
        event.alertMinutes() != null && event.alertMinutes() >= 0 && event.alertMinutes() <= 1440,
        "Choose an alert between 0 and 1440 minutes.");
    String title = field(event.title(), 120, true).strip();
    String description = field(event.description(), 2000, false).strip();
    String location = field(event.location(), 160, event.kind().equals("meeting")).strip();
    var guests = guests(me, event.participants());
    check(guests.isEmpty() || event.kind().equals("meeting"), "Only meetings can have guests.");
    var participants = new ArrayList<>(guests);
    participants.add(me);
    // Lock in the same order as contact changes, then verify the relationship.
    if (!guests.isEmpty()) {
      repository.lockParticipants(participants);
      requireContacts(me, guests);
    }
    String id = UUID.randomUUID().toString();
    repository.createEvent(
        id,
        me,
        event.kind(),
        content.encrypt(title),
        content.encrypt(description),
        content.encrypt(location),
        event.start(),
        event.end(),
        event.alertMinutes());
    repository.addOrganizer(id, me);
    if (!guests.isEmpty()) {
      repository.inviteGuests(id, guests);
      long now = clock.millis();
      repository.sendInvitations(
          guests.stream()
              .map(
                  guest ->
                      new InvitationPost(
                          channel(me, guest),
                          me,
                          UUID.randomUUID().toString(),
                          content.encrypt("Meeting invitation"),
                          now,
                          id))
              .toList());
    }
    live.notifyUsers(participants.toArray(String[]::new));
    return Map.of("id", id);
  }

  private Set<String> recipients(String id) {
    return new HashSet<>(repository.recipients(id));
  }

  @Override
  public void cancel(String id) {
    String me = access.me();
    repository.lockOwnEvent(id, me);
    var affected = recipients(id);
    repository.deleteEvent(id);
    live.notifyUsers(affected.toArray(String[]::new));
  }

  @Override
  public void respond(String id, Decision decision) {
    String me = access.me();
    String response = decision.response();
    check(
        response != null && Set.of("accepted", "ignored", "rejected").contains(response),
        "Choose how to respond.");
    String owner = repository.invitation(id, me);
    access.lockPeople(me, owner);
    requireContacts(me, List.of(owner));
    repository.lockEvent(id);
    check(repository.respond(response, id, me) == 1, "Invitation unavailable.");
    if (response.equals("ignored")) live.notifyUsers(me);
    else {
      var affected = recipients(id);
      affected.add(me);
      live.notifyUsers(affected.toArray(String[]::new));
    }
  }

  @Override
  public List<Event> invitations() {
    String me = access.me();
    return events(me, repository.invitations(me, clock.millis()));
  }

  @Override
  public List<Event> meetings(boolean history) {
    String me = access.me();
    return events(me, repository.meetings(me, clock.millis(), history));
  }

  @Override
  public List<MeetingWindow> meetingWindows(String me) {
    long now = clock.millis();
    return repository.meetingWindows(me, now, now + DAY);
  }

  @Override
  public Event details(String id) {
    String me = access.me();
    var visible = events(me, repository.eventDetails(id, me, clock.millis()));
    check(!visible.isEmpty(), "Meeting unavailable.");
    return visible.getFirst();
  }

  // Resolve only the two chat partners' invitation. Fetch the full roster on opening the card.
  @Override
  public Map<String, Card> cards(String me, String channel, List<String> ids) {
    if (ids.isEmpty()) return Map.of();
    String[] handles = channel.split(":", 2);
    String other = me.equals(handles[0]) ? handles[1] : handles[0];
    boolean connected = repository.isContact(other, clock.millis(), me);
    var cards = new HashMap<String, Card>();
    for (var row : repository.meetingCards(me, other, ids)) {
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
                content.decrypt((String) row.get("title")),
                (Long) row.get("starts_at"),
                (Long) row.get("ends_at"),
                content.decrypt((String) row.get("location")),
                organizer && response.equals("ignored") ? "pending" : response));
      }
    }
    return cards;
  }

  @Override
  public int invitationCount(String me) {
    return repository.invitationCount(me, clock.millis());
  }

  @Override
  public List<Alert> alerts(String me) {
    long now = clock.millis();
    return repository.alerts(me, now, now + DAY).stream()
        .map(row -> new Alert(row.id(), content.decrypt(row.title()), row.start()))
        .toList();
  }

  @Override
  public List<Busy> availability(String peer, String date, String zone) {
    String me = access.me();
    requireContacts(me, List.of(peer));
    LocalDate day = date(date);
    ZoneId local = zone(zone);
    long start = midnight(day, local), end = midnight(day.plusDays(1), local);
    if (holidays.contains(day)) return List.of(new Busy(start, end));
    var ranges = new ArrayList<Busy>();
    for (var row : repository.busyRanges(peer, end, start)) {
      long from = Math.max(start, row.start());
      long to = Math.min(end, row.end());
      if (!ranges.isEmpty() && ranges.getLast().end() >= from) {
        var previous = ranges.removeLast();
        from = previous.start();
        to = Math.max(to, previous.end());
      }
      ranges.add(new Busy(from, to));
    }
    return ranges;
  }

  @Override
  public List<String> conflicts(Slot slot) {
    String me = access.me();
    ZoneId local = zone(slot.zone());
    validateTime(slot.start(), slot.end());
    check(slot.end() - slot.start() <= DAY, "Choose a slot of up to one day.");
    check(slot.participants() != null && slot.participants().size() <= 101, "Choose participants.");
    var contacts = new ArrayList<>(slot.participants());
    contacts.remove(me);
    requireContacts(me, guests(me, contacts));
    if (slot.participants().isEmpty()) return List.of();
    for (var day : holidays)
      if (midnight(day, local) < slot.end() && midnight(day.plusDays(1), local) > slot.start())
        return slot.participants();
    var busy = new HashSet<>(repository.conflicts(slot.end(), slot.start(), slot.participants()));
    return slot.participants().stream().filter(busy::contains).toList();
  }

  private List<Event> events(String me, List<Map<String, Object>> rows) {
    var events = new LinkedHashMap<String, Event>();
    for (var row : rows) {
      var event =
          events.computeIfAbsent(
              (String) row.get("id"),
              id ->
                  new Event(
                      id,
                      (String) row.get("kind"),
                      content.decrypt((String) row.get("title")),
                      content.decrypt((String) row.get("description")),
                      content.decrypt((String) row.get("location")),
                      (long) row.get("starts_at"),
                      (long) row.get("ends_at"),
                      (int) row.get("alert_minutes"),
                      (String) row.get("organizer"),
                      new ArrayList<>()));
      var handle = (String) row.get("handle");
      var response = (String) row.get("response");
      if (!handle.equals(me) && response.equals("ignored")) response = "pending";
      event
          .participants()
          .add(
              new Participant(
                  handle, (String) row.get("display_name"), (String) row.get("avatar"), response));
    }
    return new ArrayList<>(events.values());
  }

  @Override
  public List<Event> calendar(String from, String to, String zone) {
    String me = access.me();
    LocalDate first = date(from), after = date(to);
    check(
        first.isBefore(after) && !after.isAfter(first.plusDays(62)),
        "Choose a range of up to 62 days.");
    ZoneId local = zone(zone);
    var events =
        events(me, repository.calendar(me, midnight(after, local), midnight(first, local)));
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
