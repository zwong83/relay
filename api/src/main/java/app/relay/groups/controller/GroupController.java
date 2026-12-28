package app.relay.groups.controller;

import app.relay.groups.application.service.GroupService;
import app.relay.shared.controller.MultipartUpload;
import java.io.IOException;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/groups")
public class GroupController {
  private final GroupService service;

  public GroupController(GroupService service) {
    this.service = service;
  }

  @PostMapping
  public Object create(@RequestBody Map<String, String> fields) {
    return service.create(fields);
  }

  @PostMapping("/{id}/picture")
  public void picture(@PathVariable String id, @RequestParam MultipartFile file)
      throws IOException {
    service.picture(id, new MultipartUpload(file));
  }

  @PostMapping("/{id}/share")
  public Object share(@PathVariable String id) {
    return service.share(id);
  }

  @GetMapping("/access/{key}")
  public Object preview(@PathVariable String key) {
    return service.preview(key);
  }

  @PostMapping("/access/{key}")
  public Object enter(@PathVariable String key) {
    return service.enter(key);
  }

  @PostMapping("/{id}/{action}")
  public void act(
      @PathVariable String id,
      @PathVariable String action,
      @RequestBody Map<String, String> fields) {
    service.act(id, action, fields);
  }
}
