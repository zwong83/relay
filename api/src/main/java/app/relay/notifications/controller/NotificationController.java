package app.relay.notifications.controller;

import app.relay.notifications.application.service.NotificationService;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class NotificationController {
  private final NotificationService notifications;

  public NotificationController(NotificationService notifications) {
    this.notifications = notifications;
  }

  @GetMapping("/notification-studio")
  public Object studio() {
    return notifications.studio();
  }

  @GetMapping("/notification-studio/recipients")
  public Object recipients(
      @RequestParam String appId,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "1") int page) {
    return notifications.recipients(appId, q, page);
  }

  @PostMapping("/notification-studio/application")
  public Object configure(@RequestBody JsonNode input) {
    return notifications.configure(input);
  }

  @PostMapping("/notification-studio/save")
  public Object save(@RequestBody JsonNode input) {
    return notifications.save(input);
  }

  @PostMapping("/v1/channels")
  public Object createChannel(
      @RequestHeader(value = "Authorization", defaultValue = "") String auth,
      @RequestBody JsonNode input) {
    return notifications.channel(auth, null, input);
  }

  @PatchMapping("/v1/channels/{id}")
  public Object editChannel(
      @RequestHeader(value = "Authorization", defaultValue = "") String auth,
      @PathVariable String id,
      @RequestBody JsonNode input) {
    return notifications.channel(auth, id, input);
  }

  @PostMapping("/v1/templates")
  public Object createTemplate(
      @RequestHeader(value = "Authorization", defaultValue = "") String auth,
      @RequestBody JsonNode input) {
    return notifications.template(auth, null, input);
  }

  @PatchMapping("/v1/templates/{id}")
  public Object editTemplate(
      @RequestHeader(value = "Authorization", defaultValue = "") String auth,
      @PathVariable String id,
      @RequestBody JsonNode input) {
    return notifications.template(auth, id, input);
  }

  @PostMapping("/v1/templates/preview")
  public Object preview(
      @RequestHeader(value = "Authorization", defaultValue = "") String auth,
      @RequestBody JsonNode input) {
    return notifications.preview(auth, input);
  }

  @PostMapping("/v1/notifications")
  public Object publish(
      @RequestHeader(value = "Authorization", defaultValue = "") String auth,
      @RequestBody JsonNode input) {
    return notifications.publish(auth, input);
  }

  @GetMapping("/v1/notifications/{id}")
  public Object receipt(
      @RequestHeader(value = "Authorization", defaultValue = "") String auth,
      @PathVariable long id) {
    return notifications.receipt(auth, id);
  }
}
