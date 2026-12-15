package com.auction.client.ui;

import java.util.Map;
import javafx.scene.layout.Region;
import javafx.scene.shape.FillRule;
import javafx.scene.shape.SVGPath;

/** Lightweight SVG icons which do not depend on the operating system font. */
public final class Icons {
  private static final Map<String, String> PATHS =
      Map.ofEntries(
          Map.entry(
              "eye",
              "M2 12C4 7 8 4 12 4s8 3 10 8c-2 5-6 8-10 8S4 17 2 12zm2.2 0c1.7 3.8 4.5"
                  + " 6 7.8 6s6.1-2.2 7.8-6C18.1 8.2 15.3 6 12 6s-6.1 2.2-7.8 6zM12"
                  + " 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8z"),
          Map.entry(
              "eye-off",
              "M3 2l19 19-1.4 1.4-3.2-3.2C15.8 19.7 14 20 12 20 8 20 4 17 2 12c.8-2"
                  + " 2-3.7 3.4-5L1.6 3.4zM7 8.6C5.9 9.5 5 10.7 4.2 12c1.7 3.8 4.5 6"
                  + " 7.8 6 1.3 0 2.6-.3 3.7-.9l-1.3-1.3A4 4 0 0 1 8.2 9.8zM12 4c4 0"
                  + " 8 3 10 8-.6 1.4-1.4 2.7-2.4 3.8l-1.4-1.4c.6-.7 1.1-1.5"
                  + " 1.6-2.4C18.1 8.2 15.3 6 12 6c-.7 0-1.4.1-2 .3L8.4 4.7C9.5 4.2"
                  + " 10.7 4 12 4z"),
          Map.entry(
              "trophy",
              "M7 3h10v3h3v3a5 5 0 0 1-5 5h-1v3h3v2H7v-2h3v-3H9a5 5 0 0"
                  + " 1-5-5V6h3V3zm-1 5a3 3 0 0 0 3 3V5H6v3zm9 3a3 3 0 0 0"
                  + " 3-3V5h-3v6z"),
          Map.entry(
              "search",
              "M10 3a7 7 0 1 0 4.9 12L21 21l-1.4 1.4-6.1-6.1A7 7 0 0 0 10 3zm0 2a5 5"
                  + " 0 1 1 0 10 5 5 0 0 1 0-10z"),
          Map.entry("bag", "M6 8h12l1 13H5L6 8zm3 0V6a3 3 0 0 1 6 0v2h-2V6a1 1 0 0 0-2 0v2H9z"),
          Map.entry(
              "watch",
              "M8 2h8l1 4a7 7 0 0 1 0 12l-1 4H8l-1-4a7 7 0 0 1 0-12zm1.6 2-.5"
                  + " 2h5.8l-.5-2zm5.5 14H8.9l.5 2h5.2zm-3.1-1a5 5 0 1 0 0-10 5 5 0 0"
                  + " 0 0 10zm0-8a3 3 0 1 1 0 6 3 3 0 0 1 0-6zm-1 1h2v2l2 1-1"
                  + " 1.7-3-1.7z"),
          Map.entry("home", "M3 11 12 3l9 8-1.5 1.5L18 11v9h-5v-6h-3v6H6v-9l-1.5 1.5z"),
          Map.entry("laptop", "M5 4h14v11H5zm2 2v7h10V6zm-5 11h20l-2 3H4z"),
          Map.entry(
              "car",
              "M5 7h14l3 7v5h-2v-2H4v2H2v-5zm1.4 2-1.5 4h14.2l-1.5-4zM6 15a1.5 1.5 0"
                  + " 1 0 0 3 1.5 1.5 0 0 0 0-3zm12 0a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0"
                  + " 0-3z"),
          Map.entry(
              "book",
              "M4 4h7a3 3 0 0 1 3 3 3 3 0 0 1 3-3h3v16h-3a3 3 0 0 0-3 2 3 3 0 0"
                  + " 0-3-2H4V4zm2 2v12h5a5 5 0 0 1 1 .1V7a1 1 0 0 0-1-1H6z"),
          Map.entry("tag", "M3 12V4h8l10 10-8 8L3 12zm5-5a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0 0-3z"),
          Map.entry("image", "M3 4h18v16H3zm2 2v12h14V6zm2 9 3-3 2 2 3-4 4 5H7z"),
          Map.entry("gavel", "m14 4 6 6-2 2-1-1-5 5 1 1-2 2-6-6 2-2 1 1 5-5-1-1 2-2zM3 20h14v2H3z"),
          Map.entry("bolt", "m13 2-9 12h7l-1 8 10-13h-7z"),
          Map.entry("chevron-down", "m6 9 6 6 6-6-1.4-1.4L12 12.2 7.4 7.6z"),
          Map.entry(
              "chat",
              "M5 3h14a3 3 0 0 1 3 3v10a3 3 0 0 1-3 3h-9l-5 3v-3a3 3 0 0 1-3-3V6"
                  + "a3 3 0 0 1 3-3zm2 8a1 1 0 1 0 2 0 1 1 0 1 0-2 0zm4 0a1 1 0 1 0 2 0"
                  + " 1 1 0 1 0-2 0zm4 0a1 1 0 1 0 2 0 1 1 0 1 0-2 0z"),
          Map.entry("mail", "M3 5h18v14H3zm2 2v.5l7 5 7-5V7l-7 5zM5 10v7h14v-7l-7 5z"),
          Map.entry(
              "logout",
              "M10 3h10a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H10v-2h10V5H10zm1 4 5 5-5"
                  + " 5v-3H3v-4h8z"));

  private Icons() {}

  /** Creates a named vector icon at the requested size. */
  public static Region icon(String name, double size) {
    String svgContent = PATHS.get(name);
    if (svgContent == null) {
      throw new IllegalArgumentException("Unknown icon: " + name);
    }

    SVGPath glyph = new SVGPath();
    glyph.setContent(svgContent);
    glyph.setFillRule(FillRule.EVEN_ODD);
    glyph.getStyleClass().add("glyph");

    Region icon =
        new Region() {
          {
            getChildren().add(glyph);
          }

          @Override
          protected void layoutChildren() {
            glyph.relocate((getWidth() - 24) / 2, (getHeight() - 24) / 2);
            double scale = Math.min(getWidth(), getHeight()) / 24;
            glyph.setScaleX(scale);
            glyph.setScaleY(scale);
          }
        };
    icon.setMinSize(size, size);
    icon.setPrefSize(size, size);
    icon.setMaxSize(size, size);
    icon.getStyleClass().add("icon");
    return icon;
  }
}
