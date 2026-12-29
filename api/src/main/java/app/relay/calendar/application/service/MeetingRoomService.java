package app.relay.calendar.application.service;

import app.relay.calendar.model.record.Attendee;
import app.relay.calendar.model.record.RoomSync;
import java.util.List;
import java.util.UUID;

public interface MeetingRoomService {
  UUID join(String id);

  List<Attendee> sync(String id, RoomSync input);

  void leave(String id, UUID session);
}
