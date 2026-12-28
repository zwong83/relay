package app.relay.contacts.application.service.impl;

import static app.relay.shared.domain.DirectChannel.first;
import static app.relay.shared.domain.DirectChannel.last;
import static app.relay.shared.domain.Rules.DAY;
import static app.relay.shared.domain.Rules.check;

import app.relay.access.application.service.AccessService;
import app.relay.contacts.application.service.ContactService;
import app.relay.contacts.domain.repository.ContactRepository;
import app.relay.updates.api.LiveUpdates;
import java.time.Clock;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class ContactServiceImpl implements ContactService {
  private final ContactRepository repository;
  private final Clock clock;
  private final LiveUpdates live;

  private final AccessService access;

  public ContactServiceImpl(
      ContactRepository repository, Clock clock, LiveUpdates live, AccessService access) {
    this.repository = repository;
    this.clock = clock;
    this.live = live;
    this.access = access;
  }

  @Override
  public String state(String me, String peer, Map<String, Object> link) {
    if (repository.hasBlock(me, peer)) return "blocked";
    if (link == null) return "none";
    long age = clock.millis() - (long) link.get("changed");
    boolean mine = me.equals(link.get("actor"));
    return switch ((String) link.get("state")) {
      case "pending" -> age >= 30 * DAY ? "none" : mine ? "sent" : "received";
      case "declined" -> !mine && age < 7 * DAY ? "cooldown" : "none";
      default -> (String) link.get("state");
    };
  }

  @Override
  public Object lookup(String handle) {
    String me = access.me();
    check(handle.matches("[A-Za-z0-9_.]{3,30}"), "Enter an exact username.");
    String peer = handle.toLowerCase(Locale.ROOT);
    check(!me.equals(peer), "Choose another person.");
    var profile = repository.profile(peer);
    var links = repository.findLink(first(peer, me), last(peer, me));
    profile.put("state", state(me, peer, links.isEmpty() ? null : links.getFirst()));
    return profile;
  }

  int count(String me) {
    return repository.connectionCount(me);
  }

  @Override
  public void change(String peer, String action) {
    String me = access.me();
    check(!me.equals(peer), "Choose a different person.");
    if (Set.of("remove", "block", "unblock", "cancel", "decline").contains(action))
      access.lockPeople(me);
    else access.lockPeople(me, peer);
    String a = first(me, peer), b = last(me, peer);
    if (!repository.hasLink(a, b)) {
      check(action.equals("request") || action.equals("block"), "No request found.");
      access.active(peer);
      repository.createLink(a, b);
    }
    var link = repository.lockLink(a, b);
    String view = state(me, peer, link);
    if (action.equals("request") && view.equals("sent")
        || action.equals("accept") && view.equals("connected")) return;
    String next =
        switch (action) {
          case "request" -> view.equals("none") && !access.blocked(me, peer) ? "pending" : null;
          case "accept" -> {
            check(count(me) < 1000 && count(peer) < 1000, "Contact limit reached.");
            yield view.equals("received") && !access.blocked(me, peer) ? "connected" : null;
          }
          case "decline" -> view.equals("received") ? "declined" : null;
          case "cancel" -> view.equals("sent") ? "none" : null;
          case "remove" -> view.equals("connected") ? "none" : null;
          case "block" -> {
            if (!view.equals("blocked")) repository.block(me, peer);
            yield "none";
          }
          case "unblock" -> {
            check(repository.unblock(me, peer) == 1, "No block found.");
            yield "none";
          }
          default -> null;
        };
    check(next != null, "Action unavailable. Refresh the contact.");
    repository.changeState(next, me, clock.millis(), a, b);
    if (next.equals("none")) repository.removeInvitations(a, b);
    live.notifyUsers(me, peer);
  }
}
