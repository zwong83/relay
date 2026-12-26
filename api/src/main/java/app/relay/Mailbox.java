package app.relay;

import static app.relay.Store.*;

import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.*;
import org.springframework.stereotype.Component;

@Component
class Mailbox {
  private final MailSender sender;
  final Store s;

  @Value("${relay.from}")
  String from;

  @Value("${relay.support}")
  String support;

  @Value("${relay.reviewer}")
  String reviewer;

  @Value("${relay.invites:}")
  String invites;

  Mailbox(MailSender sender, Store s) {
    this.sender = sender;
    this.s = s;
  }

  static String address(String raw) {
    check(
        raw != null
            && raw.length() <= 254
            && raw.matches("[^\\s@,;<>]+@[^\\s@,;<>]+\\.[^\\s@,;<>]+"),
        "Enter a valid email.");
    return raw.toLowerCase(Locale.ROOT);
  }

  void send(String to, String subject, String text) {
    var m = new SimpleMailMessage();
    m.setFrom(from);
    m.setTo(to);
    m.setSubject("Relay · " + subject);
    m.setText(text);
    sender.send(m);
  }

  void proof(String purpose, String email, String holder) {
    String code = randomKey().substring(0, 12);
    s.update("delete from proofs where email=? and purpose=? and holder=?", email, purpose, holder);
    s.update(
        "insert into proofs values (?,?,?,?,?)",
        hash(code),
        purpose,
        email,
        holder,
        s.now() + 900000);
    send(
        email,
        purpose + " verification",
        "Your Relay code is " + code + "\n\nValid for 15 minutes. Do not share this code.");
  }

  void confirm(String purpose, String email, String holder, String code) {
    check(
        code != null
            && s.update(
                    """
delete from proofs where token=? and purpose=? and email=? and holder=? and expires>?
""",
                    hash(code.trim()),
                    purpose,
                    email,
                    holder,
                    s.now())
                == 1,
        "Invalid or expired verification code.");
    s.update("delete from proofs where email=? and purpose=? and holder=?", email, purpose, holder);
  }
}
