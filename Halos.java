package com.example.elemental;

import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The halo registry. Every halo is a HaloStyle; this class knows them all, which one each element uses by default,
 * and draws the right one for a player each time it's called.
 *
 * A player's chosen halo is stored on the player (see ElementalPowers); if they haven't chosen one they get their
 * element's default halo.
 */
public final class Halos {

    private static final long PULSE_MS = 1200L;

    private final Map<String, HaloStyle> styles = new LinkedHashMap<>();
    private final Map<Element, HaloStyle> defaults = new EnumMap<>(Element.class);
    private final Map<UUID, Long> pulseUntil = new HashMap<>();

    public Halos() {
        // Built-in halos. Add new ones here.
        registerDefault(Element.FIRE, new FireHalo());
        registerDefault(Element.WIND, new WindHalo());
        registerDefault(Element.WATER, new WaterHalo());
        registerDefault(Element.EARTH, new EarthHalo());
        registerDefault(Element.DARK, new DarkHalo());
        registerDefault(Element.LIGHT, new LightHalo());
        registerDefault(Element.ACID, new AcidHalo());
        registerDefault(Element.ICE, new IceHalo());
        registerDefault(Element.LIGHTNING, new LightningHalo());
        registerDefault(Element.GOLD, new GoldHalo());

        // Special halos: not tied to an element. Only operators can give them out with /halo <id> [player].
        register(new RingHalo("akayourstruly", "Aka Your Truly", 0.3,
                Color.fromRGB(150, 60, 220), Color.fromRGB(255, 120, 200), Color.fromRGB(70, 130, 255), Color.fromRGB(255, 255, 255)));
        register(new RingHalo("redblack", "Crimson Eclipse", 0.3,
                Color.fromRGB(225, 20, 35), Color.fromRGB(25, 25, 30)));
        register(new RingHalo("bluepink", "Cotton Candy", 0.3,
                Color.fromRGB(70, 140, 255), Color.fromRGB(255, 130, 210)));
    }

    /** Make a halo available in /halo. */
    public void register(HaloStyle style) {
        styles.put(style.id().toLowerCase(), style);
    }

    /** Register a halo AND make it the default for an element. */
    public void registerDefault(Element element, HaloStyle style) {
        register(style);
        defaults.put(element, style);
    }

    public HaloStyle get(String id) {
        return id == null ? null : styles.get(id.toLowerCase());
    }

    public Collection<HaloStyle> all() {
        return styles.values();
    }

    /** The halo to use: the chosen one if it exists, otherwise the element's default. */
    public HaloStyle resolve(String chosenId, Element element) {
        HaloStyle chosen = get(chosenId);
        return chosen != null ? chosen : defaults.get(element);
    }

    /** Makes the player's halo flare for about a second (called when they use an ability). */
    public void pulse(Player p) {
        pulse(p, PULSE_MS);
    }

    /** Makes the player's halo flare for `millis` (used for timed modes like Life Steal and Solar). */
    public void pulse(Player p, long millis) {
        long until = System.currentTimeMillis() + millis;
        pulseUntil.merge(p.getUniqueId(), until, Math::max);
    }

    public void forget(UUID id) {
        pulseUntil.remove(id);
    }

    /** Draws one frame of the player's halo. Does nothing while they're invisible, dead or spectating. */
    public void render(Player p, Element element, String chosenId, double heightAboveEyes, boolean awakened) {
        if (p.isDead() || p.isInvisible() || p.getGameMode() == GameMode.SPECTATOR
                || p.hasPotionEffect(PotionEffectType.INVISIBILITY)) return;

        HaloStyle style = resolve(chosenId, element);
        if (style == null) return;

        boolean pulsing = System.currentTimeMillis() < pulseUntil.getOrDefault(p.getUniqueId(), 0L);
        HaloContext ctx = new HaloContext(p, new Fx(p, true),
                p.getEyeLocation().add(0, heightAboveEyes, 0), p.getTicksLived(), pulsing, awakened);
        style.render(ctx);
    }
}
