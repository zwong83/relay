package app.relay.identity.controller;

import app.relay.identity.application.service.IdentityService;
import app.relay.shared.controller.MultipartUpload;
import java.io.IOException;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
public class IdentityController {
  private final IdentityService service;

  public IdentityController(IdentityService service) {
    this.service = service;
  }

  @GetMapping("/auth/info")
  public Map<String, Object> info() {
    return service.info();
  }

  @PostMapping("/account/invite")
  public void invite(@RequestBody Map<String, String> input) {
    service.invite(input);
  }

  @PostMapping("/auth/code")
  public void code(@RequestBody Map<String, String> input) {
    service.code(input);
  }

  @PostMapping("/auth/register")
  public void register(@RequestBody Map<String, String> input) {
    service.register(input);
  }

  @PostMapping("/auth/login")
  public Map<String, Object> login(
      @RequestBody Map<String, String> input,
      @RequestHeader(value = "User-Agent", defaultValue = "Browser") String agent) {
    return service.login(input, agent);
  }

  @GetMapping("/account/devices")
  public Object devices() {
    return service.devices();
  }

  @PostMapping("/account/revoke")
  public void revoke(@RequestBody Map<String, String> input) {
    service.revoke(input);
  }

  @PostMapping("/auth/logout")
  public void logout() {
    service.logout();
  }

  @PostMapping("/auth/reset")
  public void reset(@RequestBody Map<String, String> input) {
    service.reset(input);
  }

  @PostMapping("/account/password")
  public void change(@RequestBody Map<String, String> input) {
    service.change(input);
  }

  @PostMapping("/account/email")
  public void email(@RequestBody Map<String, String> input) {
    service.email(input);
  }

  @PostMapping("/account/profile")
  public void profile(@RequestBody Map<String, String> input) {
    service.profile(input);
  }

  @PostMapping("/account/status")
  public void status(@RequestBody Map<String, String> input) {
    service.status(input);
  }

  @PostMapping("/account/picture")
  public void picture(@RequestParam MultipartFile file) throws IOException {
    service.picture(new MultipartUpload(file));
  }

  @PostMapping("/account/delete")
  public Object delete(@RequestBody Map<String, String> input) {
    return service.delete(input);
  }

  @PostMapping("/auth/restore")
  public void restore(@RequestBody Map<String, String> input) {
    service.restore(input);
  }
}
