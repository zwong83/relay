package app.relay.calendar.infrastructure.repository.impl;

import app.relay.calendar.domain.repository.CalendarRepository;
import app.relay.calendar.infrastructure.mapper.CalendarMapper;
import app.relay.calendar.model.record.Alert;
import app.relay.calendar.model.record.Busy;
import app.relay.calendar.model.record.InvitationPost;
import app.relay.calendar.model.record.MeetingWindow;
import app.relay.shared.infrastructure.persistence.RequiredRow;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;

@Repository
public class CalendarRepositoryImpl implements CalendarRepository {
  private final CalendarMapper mapper;

  public CalendarRepositoryImpl(CalendarMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public List<String> availableContacts(long now, String actor, Collection<String> handles) {
    return mapper.availableContacts(now, actor, handles);
  }

  @Override
  public List<String> lockParticipants(Collection<String> handles) {
    return mapper.lockParticipants(handles);
  }

  @Override
  public int createEvent(
      String id,
      String organizer,
      String kind,
      String title,
      String description,
      String location,
      long start,
      long end,
      int alertMinutes) {
    return mapper.createEvent(
        id, organizer, kind, title, description, location, start, end, alertMinutes);
  }

  @Override
  public int addOrganizer(String eventId, String handle) {
    return mapper.addOrganizer(eventId, handle);
  }

  @Override
  public int inviteGuests(String eventId, Collection<String> guests) {
    return mapper.inviteGuests(eventId, guests);
  }

  @Override
  public int sendInvitations(List<InvitationPost> invitations) {
    return mapper.sendInvitations(invitations);
  }

  @Override
  public List<String> recipients(String eventId) {
    return mapper.recipients(eventId);
  }

  @Override
  public String lockOwnEvent(String id, String organizer) {
    return RequiredRow.single(mapper.lockOwnEvent(id, organizer));
  }

  @Override
  public int deleteEvent(String id) {
    return mapper.deleteEvent(id);
  }

  @Override
  public String invitation(String id, String handle) {
    return RequiredRow.single(mapper.invitation(id, handle));
  }

  @Override
  public String lockEvent(String id) {
    return RequiredRow.single(mapper.lockEvent(id));
  }

  @Override
  public int respond(String response, String eventId, String handle) {
    return mapper.respond(response, eventId, handle);
  }

  @Override
  public boolean isContact(String peer, long now, String actor) {
    return mapper.isContact(peer, now, actor);
  }

  @Override
  public List<Map<String, Object>> meetingCards(String actor, String peer, Collection<String> ids) {
    return mapper.meetingCards(actor, peer, ids);
  }

  @Override
  public int invitationCount(String actor, long now) {
    return mapper.invitationCount(actor, now);
  }

  @Override
  public List<Alert> alerts(String handle, long now, long tomorrow) {
    return mapper.alerts(handle, now, tomorrow);
  }

  @Override
  public List<Busy> busyRanges(String handle, long end, long start) {
    return mapper.busyRanges(handle, end, start);
  }

  @Override
  public List<String> conflicts(long end, long start, Collection<String> handles) {
    return mapper.conflicts(end, start, handles);
  }

  @Override
  public List<Map<String, Object>> eventDetails(String id, String actor, long now) {
    return mapper.eventDetails(id, actor, now);
  }

  @Override
  public List<Map<String, Object>> calendar(String actor, long end, long start) {
    return mapper.calendar(actor, end, start);
  }

  @Override
  public List<Map<String, Object>> invitations(String actor, long now) {
    return mapper.invitations(actor, now);
  }

  @Override
  public List<Map<String, Object>> meetings(String actor, long now, boolean history) {
    return mapper.meetings(actor, now, history);
  }

  @Override
  public List<MeetingWindow> meetingWindows(String actor, long now, long tomorrow) {
    return mapper.meetingWindows(actor, now, tomorrow);
  }

  @Override
  public String activeMeetingLocation(String id, String actor, long now) {
    return mapper.activeMeetingLocation(id, actor, now);
  }
}
