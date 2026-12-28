package app.relay.identity.application.service.impl;

import static app.relay.shared.domain.Keys.hash;
import static app.relay.shared.domain.Keys.randomKey;
import static app.relay.shared.domain.Rules.check;

import app.relay.identity.api.Mail;
import app.relay.identity.application.service.ProofService;
import app.relay.identity.domain.repository.ProofRepository;
import java.time.Clock;
import org.springframework.stereotype.Service;

@Service
public class ProofServiceImpl implements ProofService {
  private final ProofRepository repository;
  private final Clock clock;
  private final Mail mail;

  public ProofServiceImpl(ProofRepository repository, Clock clock, Mail mail) {
    this.repository = repository;
    this.clock = clock;
    this.mail = mail;
  }

  @Override
  public void proof(String purpose, String email, String holder) {
    String code = randomKey().substring(0, 12);
    repository.clearProofs(email, purpose, holder);
    repository.insertProof(hash(code), purpose, email, holder, clock.millis() + 900000);
    mail.send(
        email,
        purpose + " verification",
        "Your Relay code is " + code + "\n\nValid for 15 minutes. Do not share this code.");
  }

  @Override
  public void confirm(String purpose, String email, String holder, String code) {
    check(
        code != null
            && repository.consumeProof(hash(code.trim()), purpose, email, holder, clock.millis())
                == 1,
        "Invalid or expired verification code.");
    repository.clearProofs(email, purpose, holder);
  }
}
