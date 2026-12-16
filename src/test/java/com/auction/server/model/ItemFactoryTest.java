package com.auction.server.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ItemFactoryTest {
  @ParameterizedTest
  @ValueSource(strings = {"ELECTRONICS", "ART", "VEHICLE", "JEWELRY", "REAL_ESTATE", "OTHER"})
  void createsCorrectCategoryAndPreservesProductAndOwner(String category) {
    Seller owner = new Seller("seller-id", "seller", "hash");
    Item item = ItemFactory.forCategory(category).create("item-id", "Sản phẩm", "Mô tả", owner);
    assertEquals(category, item.getCategory());
    assertEquals("item-id", item.getId());
    assertEquals("Sản phẩm", item.getName());
    assertEquals("Mô tả", item.getDescription());
    assertSame(owner, item.getSeller());
    switch (category) {
      case "ELECTRONICS" -> assertInstanceOf(Electronics.class, item);
      case "ART" -> assertInstanceOf(Art.class, item);
      case "VEHICLE" -> assertInstanceOf(Vehicle.class, item);
      default -> assertInstanceOf(Item.class, item);
    }
  }

  @Test
  void distinctCreatorsDispatchCreateThroughItemFactory() {
    List<ItemFactory> factories =
        List.of(
            ItemFactory.forCategory("ELECTRONICS"),
            ItemFactory.forCategory("ART"),
            ItemFactory.forCategory("VEHICLE"),
            ItemFactory.forCategory("OTHER"));
    Seller owner = new Seller("seller", "owner", "hash");

    assertEquals(factories.size(), factories.stream().map(Object::getClass).distinct().count());
    assertEquals(
        List.of("ELECTRONICS", "ART", "VEHICLE", "OTHER"),
        factories.stream()
            .map(factory -> factory.create("item", "Name", "Description", owner))
            .map(Item::getCategory)
            .toList());
  }

  @Test
  void rejectsDuplicateCategoryWithoutReplacingItsFactory() {
    ItemFactory art = ItemFactory.forCategory("ART");
    final ItemFactory electronics = ItemFactory.forCategory("ELECTRONICS");
    assertSame(art, ItemFactory.forCategory("  art "));
    assertFalse(ItemFactory.isCanonicalCategory("  art "));
    assertThrows(IllegalArgumentException.class,
        () -> ItemFactory.register(electronics, " art "));
    assertSame(art, ItemFactory.forCategory("ART"));
  }

  @Test
  void rejectsUnknownCategoryInsteadOfSilentlyCreatingOther() {
    assertThrows(IllegalArgumentException.class, () -> ItemFactory.forCategory("UNKNOWN"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "TECHNOLOGY",
        "DIGITAL",
        "VEHICLES",
        "AUTOMOTIVE",
        "CAR",
        "FASHION",
        "WATCHES",
        "COLLECTIBLES"
      })
  void rejectsFormerAliases(String category) {
    assertFalse(ItemFactory.isCanonicalCategory(category));
    assertThrows(IllegalArgumentException.class, () -> ItemFactory.forCategory(category));
  }

  @Test
  void userRoleDispatchUsesTheRuntimeSubclass() {
    List<User> users =
        List.of(
            new Bidder("b", "buyer", "hash"),
            new Seller("s", "seller", "hash"),
            new Admin("a", "admin", "hash"));
    assertEquals(
        List.of("BIDDER", "SELLER", "ADMIN"), users.stream().map(User::getRoleName).toList());
  }
}
