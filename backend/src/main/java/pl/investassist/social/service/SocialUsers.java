package pl.investassist.social.service;

import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import pl.investassist.auth.entity.User;
import pl.investassist.auth.repository.UserRepository;
import pl.investassist.common.enums.Currency;
import pl.investassist.social.entity.Friendship;
import pl.investassist.social.repository.FriendshipRepository;

final class SocialUsers {

  private SocialUsers() {}

  static List<User> acceptedFriendsOf(
      UUID userId, FriendshipRepository friendshipRepository, UserRepository userRepository) {
    Set<UUID> friendIds =
        friendshipRepository.findAllAcceptedForUser(userId).stream()
            .map(f -> otherUserId(f, userId))
            .collect(Collectors.toCollection(LinkedHashSet::new));
    return friendIds.isEmpty() ? List.of() : userRepository.findAllById(friendIds);
  }

  static String displayName(User user) {
    if (user == null) {
      return "Investor";
    }
    String first = user.getFirstName() != null ? user.getFirstName().trim() : "";
    String last = user.getLastName() != null ? user.getLastName().trim() : "";
    String combined = (first + " " + last).trim();
    return combined.isEmpty() ? "Investor" : combined;
  }

  static UUID otherUserId(Friendship friendship, UUID selfId) {
    return friendship.getRequesterId().equals(selfId)
        ? friendship.getAddresseeId()
        : friendship.getRequesterId();
  }

  static Set<Currency> targetCurrenciesFor(User owner, Collection<User> acceptedFriends) {
    Set<Currency> currencies = EnumSet.noneOf(Currency.class);
    currencies.add(owner.getBaseCurrency() != null ? owner.getBaseCurrency() : Currency.PLN);
    for (User friend : acceptedFriends) {
      if (friend != null && friend.getBaseCurrency() != null) {
        currencies.add(friend.getBaseCurrency());
      }
    }
    return currencies;
  }
}
