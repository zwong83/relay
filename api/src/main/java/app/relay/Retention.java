package app.relay;

import static app.relay.Contacts.*;
import static app.relay.Store.DAY;

import java.util.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class Retention {
  private final Store s;

  Retention(Store s) {
    this.s = s;
  }

  @Scheduled(fixedDelay = 60000)
  @Transactional
  public void sweep() {
    long now = s.now();
    s.update("delete from proofs where expires<=?", now);
    s.update("delete from devices where last_used<=?", now - 30 * DAY);
    s.update("delete from invitations where expires<=?", now);
    s.update(
        "delete from trail where (auth and at_ms<=?) or at_ms<=?", now - 90 * DAY, now - 180 * DAY);
    s.update("delete from tickets where closed<=?", now - 180 * DAY);
    for (String id :
        s.strings("select id from rooms where closed>0 and closed<=? for update", now - 30 * DAY)) {
      s.update("delete from posts where channel=?", id);
      s.update("delete from positions where channel=?", id);
      s.update("delete from rooms where id=?", id);
    }
    for (String handle :
        s.strings(
            "select handle from accounts where deletion>0 and deletion<=? and not deleted for"
                + " update",
            now)) erase(handle);
  }

  // Keep historical relationships on an opaque tombstone so a new identity
  // cannot inherit any direct thread, membership period or author credit.
  private void erase(String id) {
    String tomb = "~" + Store.randomKey().substring(0, 24);
    s.update(
        "insert into accounts(handle,display_name,deleted,created) values(?,'Deleted User',true,0)",
        tomb);
    s.revoke(id);
    s.update(
        "delete from proofs where holder=? or email=(select email from accounts where handle=?)",
        id,
        id);
    s.update("delete from positions where reader=?", id);
    s.update("delete from message_marks where reader=?", id);
    s.update("delete from reactions where actor=?", id);
    s.update("delete from custom_emoji where owner_id=?", id);
    s.update("delete from blocks where holder=? or peer=?", id, id);
    s.update("delete from invitations where invited=? or inviter=?", id, id);
    s.update("delete from join_requests where applicant=?", id);
    s.update("update rooms set successor=null where successor=?", id);
    s.update("update rooms set owner_id=? where owner_id=? and closed>0", tomb, id);
    s.update(
        "update participants set member_id=?,ended=coalesce(ended,?) where member_id=?",
        tomb,
        s.now(),
        id);
    s.update("update tickets set reporter=?,proposed_email=null where reporter=?", tomb, id);
    s.update("update tickets set target=? where target=?", tomb, id);
    s.update(
        "update tickets set assignee=null,stage='Submitted' where assignee=? and stage='Under"
            + " Review'",
        id);
    s.update("update tickets set assignee=? where assignee=?", tomb, id);
    s.update("update trail set actor=? where actor=?", tomb, id);
    s.update("update posts set author=? where author=?", tomb, id);
    for (String peer :
        s.strings(
            "select case when a=? then b else a end from links where a=? or b=?", id, id, id)) {
      String old = channel(id, peer), next = channel(tomb, peer);
      s.update("update posts set channel=? where channel=?", next, old);
      s.update("update positions set channel=? where channel=?", next, old);
      if (s.exists("posts where channel=?", next))
        s.update("insert into links(a,b) values(?,?)", first(tomb, peer), last(tomb, peer));
      s.notifyUsers(peer);
    }
    s.update("delete from links where a=? or b=?", id, id);
    s.update("delete from accounts where handle=?", id);
  }
}
