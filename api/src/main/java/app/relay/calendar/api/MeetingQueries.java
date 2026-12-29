package app.relay.calendar.api;

import app.relay.calendar.model.record.Alert;
import app.relay.calendar.model.record.Card;
import app.relay.calendar.model.record.MeetingWindow;
import java.util.List;
import java.util.Map;

public interface MeetingQueries {
  Map<String, Card> cards(String me, String channel, List<String> ids);

  int invitationCount(String me);

  List<Alert> alerts(String me);

  List<MeetingWindow> meetingWindows(String me);
}
