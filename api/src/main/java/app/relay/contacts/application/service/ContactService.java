package app.relay.contacts.application.service;

import app.relay.contacts.api.ContactQueries;

public interface ContactService extends ContactQueries {
  Object lookup(String handle);

  void change(String peer, String action);
}
