package app.relay;

import static app.relay.Store.*;

import java.util.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;

// Ephemeral two-party signaling. Media travels directly between consenting browsers.
@RestController
@RequestMapping("/api/calls")
class Calls {
  private final Store s;
  private final Map<String, Ring> current = new HashMap<>();
  private final Map<String, Long> lastRing = new HashMap<>();

  Calls(Store s) {
    this.s = s;
  }

  record Endpoint(String user, String device, UUID client) {}
  record Start(UUID client, String peer, boolean video, String offer) {}
  record Command(UUID client, UUID id, String answer) {}
  record State(UUID id, String peer, boolean video, boolean incoming, String answer) {}

  static class Ring {
    final UUID id = UUID.randomUUID();
    final Endpoint caller;
    final String peer;
    final boolean video;
    final long deadline;
    Endpoint recipient;
    String offer, answer;
    long callerUntil, peerUntil;

    Ring(Endpoint caller, Start request, long now) {
      this.caller = caller;
      peer = request.peer;
      video = request.video;
      offer = request.offer;
      deadline = now + 45000;
      callerUntil = now + 20000;
      peerUntil = deadline;
    }

    boolean expired(long now) {
      return callerUntil <= now || peerUntil <= now || (answer == null && deadline <= now);
    }
  }

  private boolean valid(Endpoint endpoint) {
    return s.exists(
        "devices d join accounts a on d.handle=a.handle where d.handle=? and d.token=?"
            + " and not d.limited and d.last_used>? and a.deletion=0 and not a.deleted"
            + " and a.suspended_until<=?",
        endpoint.user, endpoint.device, s.now() - 30 * DAY, s.now());
  }

  private void remove(Ring ring) {
    current.remove(ring.caller.user, ring);
    current.remove(ring.peer, ring);
  }

  @Scheduled(fixedDelay = 5000)
  synchronized void expire() {
    long now = s.now();
    current.values().removeIf(ring -> ring.expired(now));
    lastRing.values().removeIf(at -> at + 5000 <= now);
  }

  private Endpoint endpoint(UUID client) {
    check(client != null, "Browser identity required.");
    return new Endpoint(s.me(), s.token(), client);
  }

  private Ring find(String user) {
    var ring = current.get(user);
    if (ring == null) return null;
    if (ring.expired(s.now()) || !valid(ring.caller)
        || (ring.recipient != null && !valid(ring.recipient))
        || !s.connected(ring.caller.user, ring.peer) || s.blocked(ring.caller.user, ring.peer)) {
      remove(ring);
      return null;
    }
    return ring;
  }

  private static void description(String text) {
    check(text != null && text.startsWith("v=0") && text.length() <= 65536,
        "Invalid call description.");
  }

  @PostMapping("/start")
  synchronized State start(@RequestBody Start request) {
    var from = endpoint(request.client);
    String peer = request.peer;
    check(peer != null && !from.user.equals(peer) && s.connected(from.user, peer)
        && !s.blocked(from.user, peer), "Call unavailable.");
    s.active(peer);
    description(request.offer);
    check(find(from.user) == null && find(peer) == null, "Already on a call.");
    check(current.size() < 2000 && s.now() - lastRing.getOrDefault(from.user, 0L) >= 5000,
        "Please wait a moment before calling again.");
    var ring = new Ring(from, request, s.now());
    lastRing.put(from.user, s.now());
    current.put(from.user, ring);
    current.put(peer, ring);
    return new State(ring.id, peer, ring.video, false, null);
  }

  @PostMapping("/status")
  synchronized Object status(@RequestBody Command input) {
    var who = endpoint(input.client);
    var ring = find(who.user);
    if (ring == null) return Map.of();
    if (who.equals(ring.caller)) {
      ring.callerUntil = s.now() + 20000;
      return new State(ring.id, ring.peer, ring.video, false, ring.answer);
    }
    if (!who.user.equals(ring.peer)) return Map.of();
    if (ring.recipient == null)
      return new State(ring.id, ring.caller.user, ring.video, true, null);
    if (!who.equals(ring.recipient)) return Map.of();
    ring.peerUntil = s.now() + 20000;
    return new State(ring.id, ring.caller.user, ring.video, false, null);
  }

  private Ring require(Endpoint who, UUID id) {
    var ring = find(who.user);
    check(ring != null && ring.id.equals(id), "This call has ended.");
    return ring;
  }

  @PostMapping("/accept")
  synchronized Object accept(@RequestBody Command input) {
    var who = endpoint(input.client);
    var ring = require(who, input.id);
    check(who.user.equals(ring.peer) && ring.recipient == null, "Call already answered.");
    ring.recipient = who;
    ring.peerUntil = s.now() + 20000;
    return Map.of("offer", ring.offer);
  }

  @PostMapping("/answer")
  synchronized void answer(@RequestBody Command input) {
    var who = endpoint(input.client);
    var ring = require(who, input.id);
    check(who.equals(ring.recipient) && ring.answer == null, "Call already answered.");
    description(input.answer);
    ring.answer = input.answer;
    ring.offer = null;
  }

  @PostMapping("/end")
  synchronized void end(@RequestBody Command input) {
    var who = endpoint(input.client);
    var ring = require(who, input.id);
    check(who.equals(ring.caller) || who.equals(ring.recipient)
        || (ring.recipient == null && ring.peer.equals(who.user)), "Different call device.");
    remove(ring);
  }
}
