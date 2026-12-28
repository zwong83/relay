package app.relay.emoji.model.record;

import java.util.List;

public record Reaction(String emoji, String color, List<User> users) {}
