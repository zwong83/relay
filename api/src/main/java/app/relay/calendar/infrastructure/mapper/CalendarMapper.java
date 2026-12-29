package app.relay.calendar.infrastructure.mapper;

import app.relay.calendar.model.record.Alert;
import app.relay.calendar.model.record.Busy;
import app.relay.calendar.model.record.InvitationPost;
import app.relay.calendar.model.record.MeetingWindow;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface CalendarMapper {

  List<String> availableContacts(
      @Param("now") long now,
      @Param("actor") String actor,
      @Param("handles") Collection<String> handles);

  List<String> lockParticipants(@Param("handles") Collection<String> handles);

  int createEvent(
      @Param("id") String id,
      @Param("organizer") String organizer,
      @Param("kind") String kind,
      @Param("title") String title,
      @Param("description") String description,
      @Param("location") String location,
      @Param("start") long start,
      @Param("end") long end,
      @Param("alertMinutes") int alertMinutes);

  int addOrganizer(@Param("eventId") String eventId, @Param("handle") String handle);

  int inviteGuests(@Param("eventId") String eventId, @Param("guests") Collection<String> guests);

  int sendInvitations(@Param("invitations") List<InvitationPost> invitations);

  List<String> recipients(@Param("eventId") String eventId);

  List<String> lockOwnEvent(@Param("id") String id, @Param("organizer") String organizer);

  int deleteEvent(@Param("id") String id);

  List<String> invitation(@Param("id") String id, @Param("handle") String handle);

  List<String> lockEvent(@Param("id") String id);

  int respond(
      @Param("response") String response,
      @Param("eventId") String eventId,
      @Param("handle") String handle);

  boolean isContact(
      @Param("peer") String peer, @Param("now") long now, @Param("actor") String actor);

  List<Map<String, Object>> meetingCards(
      @Param("actor") String actor,
      @Param("peer") String peer,
      @Param("ids") Collection<String> ids);

  int invitationCount(@Param("actor") String actor, @Param("now") long now);

  List<Alert> alerts(
      @Param("handle") String handle, @Param("now") long now, @Param("tomorrow") long tomorrow);

  List<Busy> busyRanges(
      @Param("handle") String handle, @Param("end") long end, @Param("start") long start);

  List<String> conflicts(
      @Param("end") long end,
      @Param("start") long start,
      @Param("handles") Collection<String> handles);

  List<Map<String, Object>> eventDetails(
      @Param("id") String id, @Param("actor") String actor, @Param("now") long now);

  List<Map<String, Object>> calendar(
      @Param("actor") String actor, @Param("end") long end, @Param("start") long start);

  List<Map<String, Object>> invitations(@Param("actor") String actor, @Param("now") long now);

  List<Map<String, Object>> meetings(
      @Param("actor") String actor, @Param("now") long now, @Param("history") boolean history);

  List<MeetingWindow> meetingWindows(
      @Param("actor") String actor, @Param("now") long now, @Param("tomorrow") long tomorrow);

  String activeMeetingLocation(
      @Param("id") String id, @Param("actor") String actor, @Param("now") long now);
}
