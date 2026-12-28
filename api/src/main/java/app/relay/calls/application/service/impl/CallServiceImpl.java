package app.relay.calls.application.service.impl;

import static app.relay.shared.domain.Rules.DAY;
import static app.relay.shared.domain.Rules.check;

import app.relay.access.application.service.AccessService;
import app.relay.calls.application.service.CallService;
import app.relay.calls.domain.repository.CallRepository;
import app.relay.calls.model.record.Command;
import app.relay.calls.model.record.Start;
import app.relay.calls.model.record.State;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

// Ephemeral two-party signaling. Media travels directly between consenting browsers.
@Service
public class CallServiceImpl implements CallService {
  private final CallRepository repository;
  private final Clock clock;
  private final AccessService access;
  private final Map<String, Ring> current = new HashMap<>();
  private final Map<String, Long> lastRing = new HashMap<>();

  public CallServiceImpl(CallRepository repository, Clock clock, AccessService access) {
    this.repository = repository;
    this.clock = clock;
    this.access = access;
  }

  record Endpoint(String user, String device, UUID client) {}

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
      peer = request.peer();
      video = request.video();
      offer = request.offer();
      deadline = now + 45000;
      callerUntil = now + 20000;
      peerUntil = deadline;
    }

    boolean expired(long now) {
      return callerUntil <= now || peerUntil <= now || (answer == null && deadline <= now);
    }
  }

  private boolean valid(Endpoint endpoint) {
    return repository.validDevice(
        endpoint.user, endpoint.device, clock.millis() - 30 * DAY, clock.millis());
  }

  private void remove(Ring ring) {
    current.remove(ring.caller.user, ring);
    current.remove(ring.peer, ring);
  }

  @Scheduled(fixedDelay = 5000)
  synchronized void expire() {
    long now = clock.millis();
    current.values().removeIf(ring -> ring.expired(now));
    lastRing.values().removeIf(at -> at + 5000 <= now);
  }

  private Endpoint endpoint(UUID client) {
    check(client != null, "Browser identity required.");
    return new Endpoint(access.me(), access.token(), client);
  }

  private Ring find(String user) {
    var ring = current.get(user);
    if (ring == null) return null;
    if (ring.expired(clock.millis())
        || !valid(ring.caller)
        || (ring.recipient != null && !valid(ring.recipient))
        || !access.connected(ring.caller.user, ring.peer)
        || access.blocked(ring.caller.user, ring.peer)) {
      remove(ring);
      return null;
    }
    return ring;
  }

  private static void description(String text) {
    check(
        text != null && text.startsWith("v=0") && text.length() <= 65536,
        "Invalid call description.");
  }

  @Override
  public synchronized State start(Start request) {
    var from = endpoint(request.client());
    String peer = request.peer();
    check(
        peer != null
            && !from.user.equals(peer)
            && access.connected(from.user, peer)
            && !access.blocked(from.user, peer),
        "Call unavailable.");
    access.active(peer);
    description(request.offer());
    check(find(from.user) == null && find(peer) == null, "Already on a call.");
    check(
        current.size() < 2000 && clock.millis() - lastRing.getOrDefault(from.user, 0L) >= 5000,
        "Please wait a moment before calling again.");
    var ring = new Ring(from, request, clock.millis());
    lastRing.put(from.user, clock.millis());
    current.put(from.user, ring);
    current.put(peer, ring);
    return new State(ring.id, peer, ring.video, false, null);
  }

  @Override
  public synchronized Object status(Command input) {
    var who = endpoint(input.client());
    var ring = find(who.user);
    if (ring == null) return Map.of();
    if (who.equals(ring.caller)) {
      ring.callerUntil = clock.millis() + 20000;
      return new State(ring.id, ring.peer, ring.video, false, ring.answer);
    }
    if (!who.user.equals(ring.peer)) return Map.of();
    if (ring.recipient == null) return new State(ring.id, ring.caller.user, ring.video, true, null);
    if (!who.equals(ring.recipient)) return Map.of();
    ring.peerUntil = clock.millis() + 20000;
    return new State(ring.id, ring.caller.user, ring.video, false, null);
  }

  private Ring require(Endpoint who, UUID id) {
    var ring = find(who.user);
    check(ring != null && ring.id.equals(id), "This call has ended.");
    return ring;
  }

  @Override
  public synchronized Object accept(Command input) {
    var who = endpoint(input.client());
    var ring = require(who, input.id());
    check(who.user.equals(ring.peer) && ring.recipient == null, "Call already answered.");
    ring.recipient = who;
    ring.peerUntil = clock.millis() + 20000;
    return Map.of("offer", ring.offer);
  }

  @Override
  public synchronized void answer(Command input) {
    var who = endpoint(input.client());
    var ring = require(who, input.id());
    check(who.equals(ring.recipient) && ring.answer == null, "Call already answered.");
    description(input.answer());
    ring.answer = input.answer();
    ring.offer = null;
  }

  @Override
  public synchronized void end(Command input) {
    var who = endpoint(input.client());
    var ring = require(who, input.id());
    check(
        who.equals(ring.caller)
            || who.equals(ring.recipient)
            || (ring.recipient == null && ring.peer.equals(who.user)),
        "Different call device.");
    remove(ring);
  }
}
