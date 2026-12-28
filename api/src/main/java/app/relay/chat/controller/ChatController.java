package app.relay.chat.controller;

import app.relay.chat.application.service.ChatService;
import app.relay.chat.model.record.BulkAction;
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
import app.relay.shared.controller.MultipartUpload;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
public class ChatController {
  private final ChatService service;

  public ChatController(ChatService service) {
    this.service = service;
  }

  @PostMapping("/threads/{peer}/typing")
  public void typing(@PathVariable String peer, @RequestBody TypingInput input) {
    service.typing(peer, input);
  }

  @GetMapping("/threads/{peer}/typing")
  public List<Typist> typists(@PathVariable String peer) {
    return service.typists(peer);
  }

  @GetMapping("/threads/{peer}")
  public List<Entry> older(@PathVariable String peer, @RequestParam long before) {
    return service.older(peer, before);
  }

  @GetMapping("/inbox")
  public Object inbox() {
    return service.inbox();
  }

  @GetMapping("/threads/{peer}/messages/{requestId}")
  public Map<String, Boolean> receipt(@PathVariable String peer, @PathVariable UUID requestId) {
    return service.receipt(peer, requestId);
  }

  @PostMapping("/threads/{peer}/messages")
  public long send(@PathVariable String peer, @RequestBody Submission input) {
    return service.send(peer, input);
  }

  @PostMapping("/threads/{peer}/messages/{id}/reactions")
  public void react(@PathVariable String peer, @PathVariable long id, @RequestBody Symbol input) {
    service.react(peer, id, input);
  }

  @PostMapping("/threads/{peer}/messages/{id}/action")
  public void action(
      @PathVariable String peer, @PathVariable long id, @RequestBody MessageAction input) {
    service.action(peer, id, input);
  }

  @PostMapping("/threads/{peer}/messages/actions")
  public void actions(@PathVariable String peer, @RequestBody BulkAction input) {
    service.actions(peer, input);
  }

  @PostMapping("/threads/{peer}/messages/lookup")
  public List<Entry> lookup(@PathVariable String peer, @RequestBody MessageIds input) {
    return service.lookup(peer, input);
  }

  @PostMapping("/threads/{peer}/messages/upload")
  public long upload(
      @PathVariable String peer,
      @RequestParam UUID requestId,
      @RequestParam(defaultValue = "") String body,
      @RequestParam(required = false) Long replyId,
      @RequestParam("files") List<MultipartFile> files)
      throws IOException {
    return service.upload(
        peer, requestId, body, replyId, files.stream().<Upload>map(MultipartUpload::new).toList());
  }

  @GetMapping("/threads/{peer}/attachments/{id}")
  public ResponseEntity<byte[]> download(@PathVariable String peer, @PathVariable UUID id) {
    var file = service.download(peer, id);
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(file.mediaType()))
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment()
                .filename(file.name(), StandardCharsets.UTF_8)
                .build()
                .toString())
        .body(file.content());
  }

  @PostMapping("/threads/{peer}/messages/forward")
  public void forward(@PathVariable String peer, @RequestBody ForwardInput input) {
    service.forward(peer, input);
  }

  @PostMapping("/threads/{peer}/mute")
  public void mute(@PathVariable String peer, @RequestBody MuteInput input) {
    service.mute(peer, input);
  }

  @PostMapping("/threads/{peer}/pin")
  public void pin(@PathVariable String peer, @RequestBody PinInput input) {
    service.pin(peer, input);
  }

  @PostMapping("/threads/{peer}/read/{id}")
  public void read(@PathVariable String peer, @PathVariable long id) {
    service.read(peer, id);
  }
}
