package app.relay.chat.application.service;

import app.relay.chat.model.record.BulkAction;
import app.relay.chat.model.record.Download;
import app.relay.chat.model.record.Entry;
import app.relay.chat.model.record.ForwardInput;
import app.relay.chat.model.record.MessageAction;
import app.relay.chat.model.record.MessageIds;
import app.relay.chat.model.record.MuteInput;
import app.relay.chat.model.record.PinInput;
import app.relay.chat.model.record.Submission;
import app.relay.chat.model.record.TypingInput;
import app.relay.chat.model.record.Typist;
import app.relay.emoji.model.record.Symbol;
import app.relay.shared.application.Upload;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface ChatService {
  void typing(String peer, TypingInput input);

  List<Typist> typists(String peer);

  List<Entry> older(String peer, long before);

  Object inbox();

  Map<String, Boolean> receipt(String peer, UUID requestId);

  long send(String peer, Submission input);

  void react(String peer, long id, Symbol input);

  void action(String peer, long id, MessageAction input);

  void actions(String peer, BulkAction input);

  List<Entry> lookup(String peer, MessageIds input);

  long upload(String peer, UUID requestId, String body, Long replyId, List<Upload> files)
      throws IOException;

  Download download(String peer, UUID id);

  void forward(String peer, ForwardInput input);

  void mute(String peer, MuteInput input);

  void pin(String peer, PinInput input);

  void read(String peer, long id);
}
