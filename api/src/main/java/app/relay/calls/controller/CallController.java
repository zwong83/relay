package app.relay.calls.controller;

import app.relay.calls.application.service.CallService;
import app.relay.calls.model.record.Command;
import app.relay.calls.model.record.Start;
import app.relay.calls.model.record.State;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/calls")
public class CallController {
  private final CallService service;

  public CallController(CallService service) {
    this.service = service;
  }

  @PostMapping("/start")
  public State start(@RequestBody Start request) {
    return service.start(request);
  }

  @PostMapping("/status")
  public Object status(@RequestBody Command input) {
    return service.status(input);
  }

  @PostMapping("/accept")
  public Object accept(@RequestBody Command input) {
    return service.accept(input);
  }

  @PostMapping("/answer")
  public void answer(@RequestBody Command input) {
    service.answer(input);
  }

  @PostMapping("/end")
  public void end(@RequestBody Command input) {
    service.end(input);
  }
}
