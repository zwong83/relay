package app.relay.calendar.application.service.impl;

import static app.relay.shared.domain.Rules.check;

import app.relay.access.application.service.AccessService;
import app.relay.calendar.application.service.MeetingRoomService;
import app.relay.calendar.domain.repository.CalendarRepository;
import app.relay.calendar.model.record.Attendee;
import app.relay.calendar.model.record.RoomSync;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.encrypt.TextEncryptor;
import org.springframework.stereotype.Service;

// Membership and WebRTC offers are transient, just like direct calls.
@Service
public class MeetingRoomServiceImpl implements MeetingRoomService {
  private final CalendarRepository repository;
  private final AccessService access;
  private final Clock clock;
  private final TextEncryptor content;
  private final Map<String, Map<String, Seat>> rooms = new HashMap<>();

  private static class Seat {
    final UUID session = UUID.randomUUID();
    final String device;
    final boolean online;
    final Map<UUID, String> offers = new HashMap<>();
    long expires;

    Seat(String device, boolean online, long now) {
      this.device = device;
      this.online = online;
      expires = now + 20000;
    }
  }

  public MeetingRoomServiceImpl(
      CalendarRepository repository, AccessService access, Clock clock, TextEncryptor content) {
    this.repository = repository;
    this.access = access;
    this.clock = clock;
    this.content = content;
  }

  private String requireActive(String id, String me) {
    String location = repository.activeMeetingLocation(id, me, clock.millis());
    check(location != null, "This meeting is not in progress or is no longer available.");
    return location;
  }

  @Override
  public UUID join(String id) {
    String me = access.me();
    String location = content.decrypt(requireActive(id, me));
    var seat = new Seat(access.token(), location.equals("Online"), clock.millis());
    synchronized (rooms) {
      var room = rooms.computeIfAbsent(id, key -> new HashMap<>());
      // Rejoining replaces the previous browser session without duplicating attendance.
      var previous = room.put(me, seat);
      if (previous != null) room.values().forEach(peer -> peer.offers.remove(previous.session));
      return seat.session;
    }
  }

  @Override
  public List<Attendee> sync(String id, RoomSync input) {
    String me = access.me();
    requireActive(id, me);
    String device = access.token();
    synchronized (rooms) {
      var room = rooms.get(id);
      var seat = room == null ? null : room.get(me);
      long now = clock.millis();
      check(
          seat != null
              && seat.expires > now
              && seat.session.equals(input.session())
              && seat.device.equals(device),
          "Your meeting session ended. Join again to reconnect.");
      seat.expires = now + 20000;
      var signals = input.descriptions();
      if (signals != null && !signals.isEmpty()) {
        check(seat.online && signals.size() <= 100, "Invalid meeting audio request.");
        for (var sdp : signals.values())
          check(
              sdp != null && sdp.startsWith("v=0") && sdp.length() <= 65536,
              "Invalid audio description.");
      }
      var peers = new ArrayList<Attendee>();
      room.forEach(
          (handle, peer) -> {
            if (peer == seat || peer.expires <= now) return;
            if (signals != null && signals.containsKey(peer.session))
              peer.offers.put(seat.session, signals.get(peer.session));
            peers.add(new Attendee(handle, peer.session, seat.offers.remove(peer.session)));
          });
      return peers;
    }
  }

  @Override
  public void leave(String id, UUID session) {
    String me = access.me();
    String device = access.token();
    synchronized (rooms) {
      var room = rooms.get(id);
      if (room == null) return;
      var seat = room.get(me);
      if (seat != null && seat.session.equals(session) && seat.device.equals(device)) {
        room.remove(me);
        room.values().forEach(peer -> peer.offers.remove(session));
      }
      if (room.isEmpty()) rooms.remove(id);
    }
  }

  @Scheduled(fixedDelay = 5000)
  void expire() {
    long now = clock.millis();
    synchronized (rooms) {
      rooms
          .values()
          .removeIf(
              room -> {
                room.values().removeIf(seat -> seat.expires <= now);
                return room.isEmpty();
              });
    }
  }
}
