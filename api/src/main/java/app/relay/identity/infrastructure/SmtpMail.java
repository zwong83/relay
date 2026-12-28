package app.relay.identity.infrastructure;

import app.relay.identity.api.Mail;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailSender;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.stereotype.Component;

@Component
public class SmtpMail implements Mail {
  private final MailSender sender;

  public SmtpMail(MailSender sender) {
    this.sender = sender;
  }

  @Override
  public String support() {
    return support;
  }

  @Override
  public String reviewer() {
    return reviewer;
  }

  @Override
  public String invites() {
    return invites;
  }

  @Value("${relay.from}")
  private String from;

  @Value("${relay.support}")
  private String support;

  @Value("${relay.reviewer}")
  private String reviewer;

  @Value("${relay.invites:}")
  private String invites;

  @Override
  public void send(String to, String subject, String text) {
    var m = new SimpleMailMessage();
    m.setFrom(from);
    m.setTo(to);
    m.setSubject("Relay · " + subject);
    m.setText(text);
    sender.send(m);
  }
}
