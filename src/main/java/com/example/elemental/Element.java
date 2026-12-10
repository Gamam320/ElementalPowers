package com.example.elemental;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

public enum Element {
    FIRE("Fire", NamedTextColor.RED, "\u25B2", "Fire resistance + chance to ignite entities you hit"),
    WIND("Wind", NamedTextColor.AQUA, "\u2248", "No fall damage"),
    WATER("Water", NamedTextColor.BLUE, "\u25CF", "Dolphin's Grace"),
    EARTH("Earth", NamedTextColor.GREEN, "\u25C6", "+2 hearts (extra max health)");

    private final String displayName;
    private final NamedTextColor color;
    private final String glyph;
    private final String passive;

    Element(String displayName, NamedTextColor color, String glyph, String passive) {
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

    public NamedTextColor color() {
        return color;
    }

    /** Symbol used for this element's cooldown bar. */
    public String glyph() {
        return glyph;
    }

    public String passive() {
        return passive;
    }

    /** Accepts fire / wind / air / water / earth (any case). Returns null if unknown. */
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
