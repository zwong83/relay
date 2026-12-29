package app.relay.calendar.application.service;

import app.relay.calendar.api.MeetingQueries;
import app.relay.calendar.model.record.Busy;
import app.relay.calendar.model.record.Decision;
import app.relay.calendar.model.record.Event;
import app.relay.calendar.model.record.Input;
import app.relay.calendar.model.record.Slot;
import java.util.List;
import java.util.Map;

public interface CalendarService extends MeetingQueries {
  Map<String, String> create(Input event);

  void cancel(String id);

  void respond(String id, Decision decision);

  List<Event> invitations();

  List<Event> meetings(boolean history);

  Event details(String id);

  List<Busy> availability(String peer, String date, String zone);

  List<String> conflicts(Slot slot);

  List<Event> calendar(String from, String to, String zone);
}
