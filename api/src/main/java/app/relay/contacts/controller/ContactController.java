package app.relay.contacts.controller;

import app.relay.contacts.application.service.ContactService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/contacts")
public class ContactController {
  private final ContactService service;

  public ContactController(ContactService service) {
    this.service = service;
  }

  @GetMapping
  public Object lookup(@RequestParam String handle) {
    return service.lookup(handle);
  }

  @PostMapping("/{peer}/{action}")
  public void change(@PathVariable String peer, @PathVariable String action) {
    service.change(peer, action);
  }
}
