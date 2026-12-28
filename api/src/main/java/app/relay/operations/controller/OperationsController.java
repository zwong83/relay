package app.relay.operations.controller;

import app.relay.operations.application.service.OperationsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class OperationsController {
  private final OperationsService service;

  public OperationsController(OperationsService service) {
    this.service = service;
  }

  @GetMapping("/api/operations")
  public Object summary() {
    return service.summary();
  }
}
