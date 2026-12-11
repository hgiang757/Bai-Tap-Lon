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
  void rejectsRegistrationConflictsWithoutPublishingAnyNewNames() {
    ItemFactory art = ItemFactory.forCategory("ART");
    assertSame(art, ItemFactory.forCategory("  fashion "));
    assertFalse(ItemFactory.isCanonicalCategory("FASHION"));
    assertThrows(IllegalArgumentException.class,
        () -> ItemFactory.register(art, "TEST_NEW", "TEST_ALIAS", " digital "));
    assertThrows(IllegalArgumentException.class, () -> ItemFactory.forCategory("TEST_NEW"));
    assertThrows(IllegalArgumentException.class, () -> ItemFactory.forCategory("TEST_ALIAS"));
    assertEquals("ELECTRONICS",
        ItemFactory.forCategory("digital").create("id", "name", "desc", null).getCategory());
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
  void acceptsCategoryAliasesIntroducedOnMain(String category) {
    Seller owner = new Seller("seller", "owner", "hash");
    Item item = ItemFactory.forCategory(category).create("item", "Name", "Description", owner);
    assertSame(owner, item.getSeller());
    String expected =
        switch (category) {
          case "TECHNOLOGY", "DIGITAL" -> "ELECTRONICS";
          case "VEHICLES", "AUTOMOTIVE", "CAR" -> "VEHICLE";
          default -> "ART";
        };
    assertEquals(expected, item.getCategory());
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
