package com.example.elemental;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

public enum Element {
    FIRE("Fire", NamedTextColor.RED, "\u25B2", "Fire resistance + chance to ignite entities you hit"),
    WIND("Wind", NamedTextColor.AQUA, "\u2248", "No fall damage"),
    WATER("Water", NamedTextColor.BLUE, "\u25CF", "Dolphin's Grace"),
    EARTH("Earth", NamedTextColor.GREEN, "\u25C6", "+2 hearts (extra max health)"),
    DARK("Dark", NamedTextColor.DARK_PURPLE, "\u2726", "Clarity: immune to blindness and darkness"),
    LIGHT("Light", TextColor.color(0xFFE066), "\u2605", "Clarity: immune to blindness and darkness"),
    ACID("Acid", TextColor.color(0xA6FF00), "\u2666", "Immune to all negative potion effects"),
    ICE("Ice", TextColor.color(0xB8E6FF), "\u2744", "Shift + right-click boots to give them Frost Walker");

    private final String displayName;
    private final TextColor color;
    private final String glyph;
    private final String passive;

    Element(String displayName, TextColor color, String glyph, String passive) {
        this.displayName = displayName;
        this.color = color;
        this.glyph = glyph;
        this.passive = passive;
    }

    public String displayName() {
        return displayName;
    }

    public Component display() {
        return Component.text(displayName, color);
    }

    public TextColor color() {
        return color;
    }

    /** Symbol used for this element's cooldown display. */
    public String glyph() {
        return glyph;
    }

    public String passive() {
        return passive;
    }

    /** Accepts any element name, plus "air" for wind (any case). Returns null if unknown. */
    public static Element fromString(String s) {
        if (s == null) return null;
        s = s.toLowerCase();
        if (s.equals("air")) return WIND;
        for (Element e : values()) {
            if (e.name().equalsIgnoreCase(s)) return e;
        }
        return null;
    }
}
