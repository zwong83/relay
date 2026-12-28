package app.relay.emoji.application.service;

import app.relay.emoji.api.Reactions;
import app.relay.emoji.model.record.Symbol;
import java.util.List;

public interface EmojiService extends Reactions {
  List<Symbol> savedEmoji();

  void saveEmoji(Symbol input);

  void removeEmoji(Symbol input);
}
