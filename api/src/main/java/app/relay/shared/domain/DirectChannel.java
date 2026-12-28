package app.relay.shared.domain;

public final class DirectChannel {
  private DirectChannel() {}

  public static String first(String me, String peer) {
    return me.compareTo(peer) < 0 ? me : peer;
  }

  public static String last(String me, String peer) {
    return me.compareTo(peer) < 0 ? peer : me;
  }

  public static String channel(String me, String peer) {
    return first(me, peer) + ":" + last(me, peer);
  }
}
