package app.relay.calls.application.service;

import app.relay.calls.model.record.Command;
import app.relay.calls.model.record.Start;
import app.relay.calls.model.record.State;

public interface CallService {
  State start(Start request);

  Object status(Command input);

  Object accept(Command input);

  void answer(Command input);

  void end(Command input);
}
