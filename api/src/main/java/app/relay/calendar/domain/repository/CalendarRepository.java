package app.relay.calendar.domain.repository;

import app.relay.calendar.model.record.Alert;
import app.relay.calendar.model.record.Busy;
import app.relay.calendar.model.record.InvitationPost;
import app.relay.calendar.model.record.MeetingWindow;
import java.util.Collection;
import java.util.List;
import java.util.Map;

public interface CalendarRepository {

  List<String> availableContacts(long now, String actor, Collection<String> handles);

  List<String> lockParticipants(Collection<String> handles);

  int createEvent(
      String id,
      String organizer,
      String kind,
      String title,
      String description,
      String location,
      long start,
      long end,
      int alertMinutes);

  int addOrganizer(String eventId, String handle);

  int inviteGuests(String eventId, Collection<String> guests);

  int sendInvitations(List<InvitationPost> invitations);

  List<String> recipients(String eventId);

  String lockOwnEvent(String id, String organizer);

  int deleteEvent(String id);

  String invitation(String id, String handle);

  String lockEvent(String id);

  int respond(String response, String eventId, String handle);

  boolean isContact(String peer, long now, String actor);

  List<Map<String, Object>> meetingCards(String actor, String peer, Collection<String> ids);

  int invitationCount(String actor, long now);

  List<Alert> alerts(String handle, long now, long tomorrow);

  List<Busy> busyRanges(String handle, long end, long start);

  List<String> conflicts(long end, long start, Collection<String> handles);

  List<Map<String, Object>> eventDetails(String id, String actor, long now);

  List<Map<String, Object>> calendar(String actor, long end, long start);

  List<Map<String, Object>> invitations(String actor, long now);

  List<Map<String, Object>> meetings(String actor, long now, boolean history);

  List<MeetingWindow> meetingWindows(String actor, long now, long tomorrow);

  String activeMeetingLocation(String id, String actor, long now);
}
