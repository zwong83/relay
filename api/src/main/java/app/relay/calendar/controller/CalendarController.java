package app.relay.calendar.controller;

import app.relay.calendar.application.service.CalendarService;
import app.relay.calendar.application.service.MeetingRoomService;
import app.relay.calendar.model.record.Attendee;
import app.relay.calendar.model.record.Busy;
import app.relay.calendar.model.record.Decision;
import app.relay.calendar.model.record.Event;
import app.relay.calendar.model.record.Input;
import app.relay.calendar.model.record.RoomSync;
import app.relay.calendar.model.record.Slot;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/calendar")
public class CalendarController {
  private final CalendarService service;
  private final MeetingRoomService rooms;

  public CalendarController(CalendarService service, MeetingRoomService rooms) {
    this.service = service;
    this.rooms = rooms;
  }

  @PostMapping("/events")
  public Map<String, String> create(@RequestBody Input event) {
    return service.create(event);
  }

  @PostMapping("/events/{id}/cancel")
  public void cancel(@PathVariable String id) {
    service.cancel(id);
  }

  @PostMapping("/events/{id}/respond")
  public void respond(@PathVariable String id, @RequestBody Decision decision) {
    service.respond(id, decision);
  }

  @GetMapping("/invitations")
  public List<Event> invitations() {
    return service.invitations();
  }

  @GetMapping("/meetings")
  public List<Event> meetings(@RequestParam(defaultValue = "false") boolean history) {
    return service.meetings(history);
  }

  @PostMapping("/meetings/{id}/join")
  public Map<String, UUID> join(@PathVariable String id) {
    return Map.of("session", rooms.join(id));
  }

  @PostMapping("/meetings/{id}/sync")
  public List<Attendee> sync(@PathVariable String id, @RequestBody RoomSync input) {
    return rooms.sync(id, input);
  }

  @PostMapping("/meetings/{id}/leave")
  public void leave(@PathVariable String id, @RequestBody RoomSync input) {
    rooms.leave(id, input.session());
  }

  @GetMapping("/events/{id}")
  public Event details(@PathVariable String id) {
    return service.details(id);
  }

  @GetMapping("/availability")
  public List<Busy> availability(
      @RequestParam String peer, @RequestParam String date, @RequestParam String zone) {
    return service.availability(peer, date, zone);
  }

  @PostMapping("/conflicts")
  public List<String> conflicts(@RequestBody Slot slot) {
    return service.conflicts(slot);
  }

  @GetMapping
  public List<Event> calendar(
      @RequestParam String from, @RequestParam String to, @RequestParam String zone) {
    return service.calendar(from, to, zone);
  }
}
