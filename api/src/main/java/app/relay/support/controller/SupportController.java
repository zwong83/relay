package app.relay.support.controller;

import app.relay.support.application.service.SupportService;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/support")
public class SupportController {
  private final SupportService service;

  public SupportController(SupportService service) {
    this.service = service;
  }

  @PostMapping
  public Object submit(@RequestBody Map<String, String> input) {
    return service.submit(input);
  }

  @GetMapping
  public Object mine() {
    return service.mine();
  }

  @GetMapping("/queue")
  public Object queue() {
    return service.queue();
  }

  @GetMapping("/{ref}")
  public Object inspect(@PathVariable String ref) {
    return service.inspect(ref);
  }

  @PostMapping("/{ref}")
  public void review(@PathVariable String ref, @RequestBody Map<String, String> input) {
    service.review(ref, input);
  }
}
