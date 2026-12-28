package app.relay.emoji.controller;

import app.relay.emoji.application.service.EmojiService;
import app.relay.emoji.model.record.Symbol;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/emoji")
public class EmojiController {
  private final EmojiService service;

  public EmojiController(EmojiService service) {
    this.service = service;
  }

  @GetMapping
  public List<Symbol> savedEmoji() {
    return service.savedEmoji();
  }

  @PostMapping
  public void saveEmoji(@RequestBody Symbol input) {
    service.saveEmoji(input);
  }

  @PostMapping("/remove")
  public void removeEmoji(@RequestBody Symbol input) {
    service.removeEmoji(input);
  }
}
