package app.relay.contacts.infrastructure.repository.impl;

import app.relay.contacts.domain.repository.ContactRepository;
import app.relay.contacts.infrastructure.mapper.ContactMapper;
import app.relay.shared.infrastructure.persistence.RequiredRow;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;

@Repository
public class ContactRepositoryImpl implements ContactRepository {
  private final ContactMapper mapper;

  public ContactRepositoryImpl(ContactMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public boolean hasBlock(String holder, String peer) {
    return mapper.hasBlock(holder, peer);
  }

  @Override
  public Map<String, Object> profile(String handle) {
    return RequiredRow.single(mapper.profile(handle));
  }

  @Override
  public List<Map<String, Object>> findLink(String first, String second) {
    return mapper.findLink(first, second);
  }

  @Override
  public int connectionCount(String handle) {
    return mapper.connectionCount(handle);
  }

  @Override
  public boolean hasLink(String first, String second) {
    return mapper.hasLink(first, second);
  }

  @Override
  public int createLink(String first, String second) {
    return mapper.createLink(first, second);
  }

  @Override
  public Map<String, Object> lockLink(String first, String second) {
    return RequiredRow.single(mapper.lockLink(first, second));
  }

  @Override
  public int block(String holder, String peer) {
    return mapper.block(holder, peer);
  }

  @Override
  public int unblock(String holder, String peer) {
    return mapper.unblock(holder, peer);
  }

  @Override
  public int changeState(String state, String actor, long changed, String first, String second) {
    return mapper.changeState(state, actor, changed, first, second);
  }

  @Override
  public int removeInvitations(String first, String second) {
    return mapper.removeInvitations(first, second);
  }
}
