package app.relay.calendar.model.record;

public record Card(
    String id, String title, Long start, Long end, String location, String response) {
  public static Card inactive(String response) {
    return new Card(null, null, null, null, null, response);
  }
}
