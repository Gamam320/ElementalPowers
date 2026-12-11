package com.example.elemental;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityAirChangeEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionEffectTypeCategory;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public final class ElementalPowers extends JavaPlugin implements Listener, TabExecutor {

    private NamespacedKey elementKey;
    private NamespacedKey healthKey;
    private Abilities abilities;
    private ElementCore core;
    private TrustManager trust;
    private Halos halos;
    private Modes modes;
    private Lunge lunge;

    /** the victim of the ability hit currently being applied (see markTrueDamage) */
    private volatile UUID trueTarget;
    private volatile boolean trueShield;

    /** players whose air-bubble bar is currently showing a cooldown, and the last air value we set */
    private final Set<UUID> bubbleActive = new HashSet<>();
    private final Map<UUID, Integer> bubbleLast = new HashMap<>();
    private boolean settingAir;
    private NamespacedKey haloKey;

    /** players whose element roll animation is running -> the element it will land on */
    private final Map<UUID, Element> rolling = new HashMap<>();
    private final Map<UUID, BukkitTask> rollTasks = new HashMap<>();
    /** ticks between roll frames: starts fast and slows right down so it "lands" on the result */
    private static final int[] ROLL_GAPS = {2, 2, 2, 2, 2, 2, 3, 3, 3, 4, 4, 5, 6, 7, 9, 11, 14};

    /** player -> (ability name -> time in ms when it's ready again) */
    private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();
    /** stops a single right-click from using two Cores */
    private final Map<UUID, Long> lastReroll = new HashMap<>();

    // cooldown UI bookkeeping (so we only send packets when something actually changed)
    private final Map<UUID, Component> lastUi = new HashMap<>();
    private final Map<UUID, Long> lastUiSent = new HashMap<>();
    private final Map<UUID, Long> holdUntil = new HashMap<>();
    /** player -> {slot, expiry millis}: briefly marks a slot red after a failed use (e.g. grapple missed) */
    private final Map<UUID, long[]> failFlash = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        elementKey = new NamespacedKey(this, "element");
        healthKey = new NamespacedKey(this, "earth_health");
        haloKey = new NamespacedKey(this, "halo");
        Fx.showOwnAbilityParticles = getConfig().getBoolean("show-own-ability-particles", false);
        halos = new Halos();
        modes = new Modes(this);
        lunge = new Lunge(this);
        abilities = new Abilities(this);
        core = new ElementCore(this);
        core.registerRecipe();
        trust = new TrustManager(this);
        trust.load();

        getServer().getPluginManager().registerEvents(this, this);
        for (String name : List.of("element", "ability", "ability1", "ability2", "ability3", "abilities", "trust", "halo")) {
            var cmd = getCommand(name);
            if (cmd != null) {
                cmd.setExecutor(this);
                cmd.setTabCompleter(this);
            }
        }

        // Re-apply passives every 5s (covers milk buckets, death, effect clearing, etc.)
        getServer().getScheduler().runTaskTimer(this, () -> {
            for (Player p : getServer().getOnlinePlayers()) applyPassives(p);
        }, 20L, 100L);

        // Halo: ALWAYS on above everyone's head who has an element, except while invisible.
        getServer().getScheduler().runTaskTimer(this, () -> {
            double height = getConfig().getDouble("halo-height", 0.62);
            for (Player p : getServer().getOnlinePlayers()) {
                Element e = getElement(p);
                if (e == null || rolling.containsKey(p.getUniqueId())) continue;
                halos.render(p, e, p.getPersistentDataContainer().get(haloKey, PersistentDataType.STRING), height);
            }
        }, 20L, 2L);

        // Cooldown display (only sends a packet when it changed, or once every 1.5s to keep it on screen)
        getServer().getScheduler().runTaskTimer(this, this::updateCooldownUis, 20L, 2L);

        // Lunge: hand the enchantment back to spears whose cooldown is over
        getServer().getScheduler().runTaskTimer(this, () -> {
            for (Player p : getServer().getOnlinePlayers()) lunge.restoreDue(p);
        }, 40L, 20L);
    }

    // ------------------------------------------------------------ COOLDOWN UI

    private void updateCooldownUis() {
        boolean text = getConfig().getBoolean("cooldown-ui", true);
        boolean bubbles = getConfig().getBoolean("cooldown-bubbles", true);
        long now = System.currentTimeMillis();
        for (Player p : getServer().getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            Element e = getElement(p);
            if (e == null || rolling.containsKey(id)) {
                releaseBubbles(p);
                continue;
            }

            if (bubbles) updateBubbles(p, e, now);
            else releaseBubbles(p);

            if (!text) continue;
            if (now < holdUntil.getOrDefault(id, 0L)) continue; // a message is being shown

            Component ui = buildCooldownUi(p, e, now);
            boolean same = ui.equals(lastUi.get(id));
            if (same && now - lastUiSent.getOrDefault(id, 0L) < 1500L) continue;

            p.sendActionBar(ui);
            lastUi.put(id, ui);
            lastUiSent.put(id, now);
        }
    }

    // ---- the air-bubble bar (sits above the food bar, like the bubbles when you're underwater)

    /**
     * While any ability is cooling down, the bubble row above your food bar fills up as the SLOWEST cooldown
     * recovers (10 bubbles = fully ready). When everything is ready it disappears. Underwater it steps aside
     * and your real air is restored, so drowning is never affected. (Minecraft only draws this row in
     * survival/adventure, so creative players just get the text line.)
     */
    private void updateBubbles(Player p, Element e, long now) {
        UUID id = p.getUniqueId();
        Map<String, Long> cd = cooldowns.getOrDefault(id, Map.of());

        boolean cooling = false;
        long worst = 0L;
        double progress = 1.0;
        for (Abilities.Ability ab : abilities.list(e)) {
            long remain = Math.max(0L, cd.getOrDefault(ab.name(), 0L) - now);
            if (remain > worst) {
                worst = remain;
                progress = 1.0 - remain / (ab.cooldownSeconds() * 1000.0);
                cooling = true;
            }
        }
        if (!cooling || p.isUnderWater() || p.isDead()) {
            releaseBubbles(p);
            return;
        }

        int max = p.getMaximumAir();
        int target = (int) Math.round(Math.max(0.0, Math.min(1.0, progress)) * max);
        target = Math.min(target, max - 1); // at max the bubbles would hide
        Integer last = bubbleLast.get(id);
        if (last == null || Math.abs(last - target) >= Math.max(1, max / 40)) {
            setAir(p, target);
            bubbleLast.put(id, target);
        }
        bubbleActive.add(id);
    }

    /** Gives the player their normal air back and stops the bubble bar. */
    private void releaseBubbles(Player p) {
        UUID id = p.getUniqueId();
        if (bubbleActive.remove(id)) {
            bubbleLast.remove(id);
            setAir(p, p.getMaximumAir());
        }
    }

    private void setAir(Player p, int air) {
        settingAir = true;
        try {
            p.setRemainingAir(air);
        } finally {
            settingAir = false;
        }
    }

    /** While the bubble bar is showing, stop Minecraft refilling your air on land (that would reset the bar). */
    @EventHandler(ignoreCancelled = true)
    public void onAirChange(EntityAirChangeEvent ev) {
        if (settingAir || !(ev.getEntity() instanceof Player p) || !bubbleActive.contains(p.getUniqueId())) return;
        if (p.isUnderWater()) return;
        if (ev.getAmount() > p.getRemainingAir()) ev.setCancelled(true);
    }

    // ---- the text line

    /**
     * Compact text line next to the hunger bar, e.g.   1 Explosion ✔   2 Flame Bolt 9
     *   name in your element's colour + ✔ = ready      grey name + number = seconds left
     * Active timed abilities show ON (or how many Ice Shards are left). If you're holding a spear with
     * Lunge, its cooldown is added at the end. Pushed right with leading spaces (action bars are centred).
     */
    private Component buildCooldownUi(Player p, Element e, long now) {
        Map<String, Long> cd = cooldowns.getOrDefault(p.getUniqueId(), Map.of());
        long[] flash = failFlash.get(p.getUniqueId());
        int offset = Math.max(0, getConfig().getInt("cooldown-ui-offset", 40));

        TextComponent.Builder b = Component.text();
        b.append(Component.text(" ".repeat(offset)));

        List<Abilities.Ability> list = abilities.list(e);
        for (int i = 0; i < list.size(); i++) {
            Abilities.Ability ab = list.get(i);
            long remain = Math.max(0L, cd.getOrDefault(ab.name(), 0L) - now);
            boolean ready = remain == 0L;
            boolean flashing = flash != null && flash[0] == i + 1 && now < flash[1];

            b.append(Component.text((i + 1) + " ", flashing ? NamedTextColor.RED : NamedTextColor.DARK_GRAY));
            b.append(Component.text(ab.name(), ready ? e.color() : NamedTextColor.GRAY));

            String active = modes.activeLabel(p, ab.name());
            if (active != null) {
                b.append(Component.text(" " + active, e.color(), TextDecoration.BOLD));
            } else if (ready) {
                b.append(Component.text(" \u2714", NamedTextColor.GREEN));
            } else {
                b.append(Component.text(" " + (int) Math.ceil(remain / 1000.0), NamedTextColor.WHITE));
            }
            if (i < list.size() - 1) b.append(Component.text("   "));
        }

        Integer lungeLeft = lunge.secondsLeft(p);
        if (lungeLeft != null) {
            b.append(Component.text("   "));
            b.append(Component.text("Lunge", lungeLeft == 0 ? NamedTextColor.WHITE : NamedTextColor.GRAY));
            b.append(lungeLeft == 0
                    ? Component.text(" \u2714", NamedTextColor.GREEN)
                    : Component.text(" " + lungeLeft, NamedTextColor.WHITE));
        }
        return b.build();
    }

    /** Shows a short message on the action bar and keeps the cooldown UI from overwriting it for 1.5s. */
    void say(Player p, Component message) {
        p.sendActionBar(message);
        holdUntil.put(p.getUniqueId(), System.currentTimeMillis() + 1500L);
        lastUi.remove(p.getUniqueId());
    }

    @Override
    public void onDisable() {
        // anyone mid-roll gets their element right now so nothing is lost
        for (Player p : getServer().getOnlinePlayers()) {
            finishRollNow(p);
            releaseBubbles(p);
        }
    }

    // ------------------------------------------------------------ TRUE DAMAGE

    /** Called by Abilities just before it damages `victim`, so onAbilityDamage knows to strip the reductions. */
    void markTrueDamage(UUID victim, boolean breakShield) {
        trueTarget = victim;
        trueShield = breakShield;
    }

    void clearTrueDamage() {
        trueTarget = null;
        trueShield = false;
    }

    /**
     * Ability damage ignores armor, Protection-type enchantments and the Resistance effect (and a raised shield,
     * for Quake). This runs for the one hit the plugin is applying and zeroes those reductions.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    @SuppressWarnings("deprecation")
    public void onAbilityDamage(EntityDamageEvent ev) {
        UUID target = trueTarget;
        if (target == null || !ev.getEntity().getUniqueId().equals(target)) return;
        zeroModifier(ev, EntityDamageEvent.DamageModifier.ARMOR);
        zeroModifier(ev, EntityDamageEvent.DamageModifier.MAGIC);       // enchantments (Protection etc.)
        zeroModifier(ev, EntityDamageEvent.DamageModifier.RESISTANCE);
        if (trueShield) zeroModifier(ev, EntityDamageEvent.DamageModifier.BLOCKING);
    }

    @SuppressWarnings("deprecation")
    private static void zeroModifier(EntityDamageEvent ev, EntityDamageEvent.DamageModifier modifier) {
        if (ev.isApplicable(modifier)) ev.setDamage(modifier, 0);
    }

    public Abilities abilities() {
        return abilities;
    }

    public Halos halos() {
        return halos;
    }

    Modes modes() {
        return modes;
    }

    public boolean isTrusted(Player a, Player b) {
        return trust.areTrusted(a.getUniqueId(), b.getUniqueId());
    }

    // ------------------------------------------------------------- ELEMENT ROLL

    /**
     * Slot-machine style roll: the four element names flash on screen with matching particles and a ticking
     * sound, slowing down until it lands on `target`. The element is only applied when it lands.
     */
    private void startRoll(Player p, Element target, long delayTicks) {
        UUID id = p.getUniqueId();
        BukkitTask old = rollTasks.remove(id);
        if (old != null) old.cancel();
        rolling.put(id, target);
        lastUi.remove(id);

        Element[] order = Element.values();
        int frames = ROLL_GAPS.length;
        // pick the starting element so the LAST frame shown is the target
        int startIdx = Math.floorMod(target.ordinal() - (frames - 1), order.length);

        BukkitTask task = new BukkitRunnable() {
            int tick = 0;
            int frame = 0;
            int next = 0;

            @Override
            public void run() {
                if (!p.isOnline()) {
                    cancel();
                    return;
                }
                if (tick == next) {
                    if (frame < frames) {
                        Element shown = order[(startIdx + frame) % order.length];
                        int gap = ROLL_GAPS[frame];
                        p.showTitle(Title.title(shown.display().decorate(TextDecoration.BOLD), rollSubtitle(shown),
                                Title.Times.times(Duration.ZERO, Duration.ofMillis(gap * 50L + 150L), Duration.ZERO)));
                        p.playSound(p.getLocation(), "block.note_block.hat", 0.8f, 0.8f + frame * 0.05f);
                        abilities.rollEffect(p, shown);
                        next += gap;
                        frame++;
                    } else {
                        // landed
                        rollTasks.remove(id);
                        rolling.remove(id);
                        setElement(p, target);
                        announce(p, target);
                        p.playSound(p.getLocation(), "entity.player.levelup", 1.0f, 1.0f);
                        cancel();
                        return;
                    }
                }
                tick++;
            }
        }.runTaskTimer(this, Math.max(0L, delayTicks), 1L);
        rollTasks.put(id, task);
    }

    /** Shows the element before and after the current one, dimmed, so the names visibly "spin" past. */
    private Component rollSubtitle(Element current) {
        Element[] all = Element.values();
        Element before = all[Math.floorMod(current.ordinal() - 1, all.length)];
        Element after = all[(current.ordinal() + 1) % all.length];
        return Component.text()
                .append(Component.text(before.displayName(), NamedTextColor.DARK_GRAY))
                .append(Component.text("   "))
                .append(Component.text(current.displayName(), current.color(), TextDecoration.BOLD))
                .append(Component.text("   "))
                .append(Component.text(after.displayName(), NamedTextColor.DARK_GRAY))
                .build();
    }

    /** Ends a roll immediately and gives the player the element it was heading for (used on quit / shutdown). */
    private void finishRollNow(Player p) {
        UUID id = p.getUniqueId();
        BukkitTask task = rollTasks.remove(id);
        if (task != null) task.cancel();
        Element target = rolling.remove(id);
        if (target != null) setElement(p, target);
    }

    private void cancelRoll(Player p) {
        BukkitTask task = rollTasks.remove(p.getUniqueId());
        if (task != null) task.cancel();
        rolling.remove(p.getUniqueId());
    }

    // ------------------------------------------------------------ ELEMENT DATA

    public Element getElement(Player p) {
        String s = p.getPersistentDataContainer().get(elementKey, PersistentDataType.STRING);
        return s == null ? null : Element.fromString(s);
    }

    public void setElement(Player p, Element e) {
        clearPassives(p);
        if (e == null) {
            p.getPersistentDataContainer().remove(elementKey);
        } else {
            p.getPersistentDataContainer().set(elementKey, PersistentDataType.STRING, e.name());
        }
        applyPassives(p);
    }

    /** Random element, never the one passed in (pass null for "any"). */
    private Element randomElement(Element exclude) {
        List<Element> pool = new ArrayList<>(List.of(Element.values()));
        if (exclude != null) pool.remove(exclude);
        return pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
    }

    private void announce(Player p, Element e) {
        p.showTitle(Title.title(e.display().decorate(TextDecoration.BOLD),
                Component.text(e.passive(), NamedTextColor.GRAY)));
        p.sendMessage(Component.text("Your element is ", NamedTextColor.GRAY).append(e.display())
                .append(Component.text(". Passive: " + e.passive(), NamedTextColor.GRAY)));
        p.sendMessage(Component.text("Abilities: /a1 /a2 /a3 (or F / Shift+F). /ability lists them.", NamedTextColor.GRAY));
        abilities.burst(p, e);
    }

    // ----------------------------------------------------------------- PASSIVES
    // Wind (no fall damage) and Fire (ignite chance) are handled in the event listeners below.

    private void applyPassives(Player p) {
        Element e = getElement(p);
        if (e == null) return;
        switch (e) {
            case FIRE -> giveInfinite(p, PotionEffectType.FIRE_RESISTANCE);
            case WATER -> giveInfinite(p, PotionEffectType.DOLPHINS_GRACE);
            case EARTH -> addBonusHearts(p);
            case DARK, LIGHT -> { // Clarity
                p.removePotionEffect(PotionEffectType.BLINDNESS);
                p.removePotionEffect(PotionEffectType.DARKNESS);
            }
            case ACID -> { // no negative potion effects at all
                for (PotionEffect active : p.getActivePotionEffects()) {
                    if (active.getType().getCategory() == PotionEffectTypeCategory.HARMFUL) {
                        p.removePotionEffect(active.getType());
                    }
                }
            }
            default -> { }
        }
    }

    private void clearPassives(Player p) {
        for (PotionEffectType t : List.of(PotionEffectType.FIRE_RESISTANCE, PotionEffectType.DOLPHINS_GRACE)) {
            PotionEffect cur = p.getPotionEffect(t);
            if (cur != null && cur.isInfinite()) p.removePotionEffect(t);
        }
        AttributeInstance hp = p.getAttribute(Attribute.MAX_HEALTH);
        if (hp != null && hp.getModifier(healthKey) != null) hp.removeModifier(healthKey);
    }

    private void giveInfinite(Player p, PotionEffectType type) {
        PotionEffect cur = p.getPotionEffect(type);
        if (cur == null || !cur.isInfinite()) {
            p.addPotionEffect(new PotionEffect(type, PotionEffect.INFINITE_DURATION, 0, true, false, true));
        }
    }

    private void addBonusHearts(Player p) {
        AttributeInstance hp = p.getAttribute(Attribute.MAX_HEALTH);
        if (hp == null || hp.getModifier(healthKey) != null) return;
        hp.addModifier(new AttributeModifier(healthKey, 4.0, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.ANY));
        p.setHealth(Math.min(hp.getValue(), p.getHealth() + 4.0)); // fill the new hearts
    }

    // ------------------------------------------------------------------ ABILITIES

    public void useAbility(Player p, int slot) {
        if (rolling.containsKey(p.getUniqueId())) return; // still rolling an element
        Element e = getElement(p);
        if (e == null) {
            say(p, Component.text("You don't have an element yet.", NamedTextColor.RED));
            return;
        }
        Abilities.Ability ab = abilities.get(e, slot);
        if (ab == null) {
            say(p, Component.text(e.name() + " has abilities 1-" + abilities.list(e).size() + " only", NamedTextColor.RED));
            return;
        }

        UUID id = p.getUniqueId();
        Map<String, Long> cd = cooldowns.computeIfAbsent(id, k -> new HashMap<>());
        long now = System.currentTimeMillis();

        // On cooldown: do nothing at all. No work, no messages (the cooldown UI already shows the timer).
        if (now < cd.getOrDefault(ab.name(), 0L)) return;

        if (ab.action().test(p)) {
            cd.put(ab.name(), now + ab.cooldownSeconds() * 1000L);
            halos.pulse(p); // the halo flares for a moment
        } else {
            failFlash.put(id, new long[]{slot, now + 1000L});
        }
        lastUi.remove(id); // refresh the cooldown UI on the next tick
    }

    /** True if this ability is currently on cooldown for the player. */
    private boolean onCooldown(Player p, Element e, int slot) {
        Abilities.Ability ab = abilities.get(e, slot);
        if (ab == null) return false;
        Map<String, Long> cd = cooldowns.get(p.getUniqueId());
        return cd != null && System.currentTimeMillis() < cd.getOrDefault(ab.name(), 0L);
    }

    /** Which ability slot a typed command refers to (/a1, /ability2, /a 3, /ab 1 ...), or -1 if it isn't one. */
    private static int commandSlot(String message) {
        String s = message.startsWith("/") ? message.substring(1) : message;
        String[] parts = s.trim().toLowerCase().split("\\s+");
        if (parts.length == 0) return -1;
        String label = parts[0];
        int colon = label.indexOf(':');
        if (colon >= 0) label = label.substring(colon + 1); // elementalpowers:a1
        switch (label) {
            case "a1", "ability1": return 1;
            case "a2", "ability2": return 2;
            case "a3", "ability3": return 3;
            case "a", "ab", "ability":
                if (parts.length >= 2) {
                    try {
                        return Integer.parseInt(parts[1]);
                    } catch (NumberFormatException ignored) {
                        return -1;
                    }
                }
                return -1;
            default:
                return -1;
        }
    }

    // --------------------------------------------------------------------- EVENTS

    @EventHandler
    public void onJoin(PlayerJoinEvent ev) {
        Player p = ev.getPlayer();
        p.discoverRecipe(core.recipeKey());
        trust.rememberName(p);

        if (getElement(p) == null && getConfig().getBoolean("random-element-on-join", true)) {
            // small delay so the roll isn't lost behind the join screen
            startRoll(p, randomElement(null), 30L);
        } else {
            applyPassives(p);
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent ev) {
        Player p = ev.getPlayer();
        getServer().getScheduler().runTask(this, () -> applyPassives(p));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent ev) {
        finishRollNow(ev.getPlayer());
        releaseBubbles(ev.getPlayer());
        UUID id = ev.getPlayer().getUniqueId();
        cooldowns.remove(id);
        lastReroll.remove(id);
        lastUi.remove(id);
        lastUiSent.remove(id);
        holdUntil.remove(id);
        failFlash.remove(id);
        halos.forget(id);
        modes.forget(id);
    }

    /** WIND passive: no fall damage. */
    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent ev) {
        if (ev.getCause() == EntityDamageEvent.DamageCause.FALL
                && ev.getEntity() instanceof Player p
                && getElement(p) == Element.WIND) {
            ev.setCancelled(true);
        }
    }

    /** FIRE passive: chance to ignite what you hit. */
    @EventHandler(ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent ev) {
        if (ev.getDamager() instanceof Player p
                && getElement(p) == Element.FIRE
                && ev.getEntity() instanceof LivingEntity target
                && !target.equals(p)
                && !(target instanceof Player other && isTrusted(p, other))
                && ThreadLocalRandom.current().nextDouble() < getConfig().getDouble("ignite-chance", 0.15)) {
            target.setFireTicks(100);
        }
    }

    // ------------------------------------------------------- ELEMENT PASSIVES + MODES

    /** Clarity (Dark/Light) blocks blindness and darkness; Acid blocks every negative effect. */
    @EventHandler(ignoreCancelled = true)
    public void onPotionEffect(EntityPotionEffectEvent ev) {
        if (!(ev.getEntity() instanceof Player p)) return;
        PotionEffect incoming = ev.getNewEffect();
        if (incoming == null) return;
        Element e = getElement(p);
        if (e == null) return;

        PotionEffectType type = incoming.getType();
        boolean blocked = switch (e) {
            case DARK, LIGHT -> type.equals(PotionEffectType.BLINDNESS) || type.equals(PotionEffectType.DARKNESS);
            case ACID -> type.getCategory() == PotionEffectTypeCategory.HARMFUL;
            default -> false;
        };
        if (blocked) ev.setCancelled(true);
    }

    /** ICE passive: shift + right-click boots to give them Frost Walker. */
    @EventHandler(ignoreCancelled = true)
    public void onIceBoots(PlayerInteractEvent ev) {
        if (ev.getAction() != Action.RIGHT_CLICK_AIR && ev.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = ev.getPlayer();
        if (!p.isSneaking() || getElement(p) != Element.ICE || rolling.containsKey(p.getUniqueId())) return;

        EquipmentSlot hand = ev.getHand();
        if (hand == null) return;
        ItemStack boots = p.getInventory().getItem(hand);
        if (boots == null || !boots.getType().name().endsWith("_BOOTS")) return;

        ev.setCancelled(true); // don't equip them
        if (boots.getEnchantmentLevel(Enchantment.FROST_WALKER) > 0) {
            say(p, Component.text("These boots already have Frost Walker.", NamedTextColor.GRAY));
            return;
        }
        boots.addUnsafeEnchantment(Enchantment.FROST_WALKER, 2);
        p.getInventory().setItem(hand, boots);
        p.playSound(p.getLocation(), "block.amethyst_block.chime", 1.0f, 1.4f);
        say(p, Component.text("Frost Walker added to your boots.", Element.ICE.color()));
    }

    /** DARK Life Steal / LIGHT Solar: they change how your normal hits behave. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSolarHit(EntityDamageByEntityEvent ev) {
        modes.solarHit(ev);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLifeStealHit(EntityDamageByEntityEvent ev) {
        modes.lifeStealHit(ev);
    }

    @EventHandler
    public void onSwing(PlayerAnimationEvent ev) {
        modes.swing(ev);
        if (ev.getAnimationType() == org.bukkit.event.player.PlayerAnimationType.ARM_SWING) lunge.onSwing(ev.getPlayer());
    }

    // ------------------------------------------------------------- FROZEN PLAYERS
    // While Freeze is active on a player they can't move, turn their camera, glide, teleport,
    // get launched (lunge, riptide, wind charge, fireworks, knockback), place blocks (webs) or use items.

    /** Cancelling a move packet snaps the player back, which also locks the camera in place. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onFrozenMove(PlayerMoveEvent ev) {
        if (abilities.anyFrozen() && abilities.isFrozen(ev.getPlayer())) ev.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFrozenVelocity(PlayerVelocityEvent ev) {
        if (abilities.anyFrozen() && abilities.isFrozen(ev.getPlayer())) ev.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFrozenGlide(EntityToggleGlideEvent ev) {
        if (ev.isGliding() && ev.getEntity() instanceof Player p && abilities.isFrozen(p)) ev.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFrozenTeleport(PlayerTeleportEvent ev) {
        if (!abilities.anyFrozen() || !abilities.isFrozen(ev.getPlayer())) return;
        PlayerTeleportEvent.TeleportCause cause = ev.getCause();
        if (cause == PlayerTeleportEvent.TeleportCause.ENDER_PEARL
                || cause == PlayerTeleportEvent.TeleportCause.CONSUMABLE_EFFECT) {
            ev.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFrozenPlace(BlockPlaceEvent ev) {
        if (abilities.anyFrozen() && abilities.isFrozen(ev.getPlayer())) ev.setCancelled(true);
    }

    /**
     * Stops starting any item use (spear lunge, trident riptide, pearls, fireworks, wind charges, buckets...).
     * The one exception: frozen players can still EAT. (Chorus fruit is excluded, it teleports.)
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onFrozenInteract(PlayerInteractEvent ev) {
        if (!abilities.anyFrozen() || !abilities.isFrozen(ev.getPlayer())) return;

        boolean rightClick = ev.getAction() == Action.RIGHT_CLICK_AIR || ev.getAction() == Action.RIGHT_CLICK_BLOCK;
        ItemStack item = ev.getItem();
        if (rightClick && item != null && item.getType().isEdible() && item.getType() != Material.CHORUS_FRUIT) {
            ev.setUseInteractedBlock(Event.Result.DENY); // eat the food, but don't open/press anything
            return;
        }
        ev.setCancelled(true);
    }

    /**
     * Request limiter: if someone spams /a1 (or a key bound to it) while that ability is on cooldown, the
     * command is dropped right here, before Minecraft even parses or runs it. No messages, no work.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent ev) {
        int slot = commandSlot(ev.getMessage());
        if (slot < 1) return;
        Player p = ev.getPlayer();
        Element e = getElement(p);
        if (e != null && onCooldown(p, e, slot)) ev.setCancelled(true);
    }

    /** Hotkeys: F = ability 1, Shift+F = ability 2. */
    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent ev) {
        Player p = ev.getPlayer();
        if (!getConfig().getBoolean("hotkeys", true) || getElement(p) == null) return;
        ev.setCancelled(true);
        useAbility(p, p.isSneaking() ? 2 : 1); // does nothing at all if that ability is still cooling down
    }

    /** Right-click an Elemental Core to reroll your element. */
    @EventHandler
    public void onUseCore(PlayerInteractEvent ev) {
        if (ev.getAction() != Action.RIGHT_CLICK_AIR && ev.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (!core.isCore(ev.getItem())) return;

        Player p = ev.getPlayer();
        if (abilities.isFrozen(p)) return;
        if (rolling.containsKey(p.getUniqueId())) {
            ev.setCancelled(true); // already rolling
            return;
        }
        // let people still open chests, crafting tables etc. unless they're sneaking
        if (ev.getAction() == Action.RIGHT_CLICK_BLOCK && ev.getClickedBlock() != null
                && ev.getClickedBlock().getType().isInteractable() && !p.isSneaking()) return;

        ev.setCancelled(true);

        long now = System.currentTimeMillis();
        if (now - lastReroll.getOrDefault(p.getUniqueId(), 0L) < 500) return;
        lastReroll.put(p.getUniqueId(), now);

        EquipmentSlot hand = ev.getHand();
        if (hand == null) return;
        ItemStack inHand = p.getInventory().getItem(hand);
        if (!core.isCore(inHand)) return;
        if (inHand.getAmount() <= 1) p.getInventory().setItem(hand, null);
        else inHand.setAmount(inHand.getAmount() - 1);

        startRoll(p, randomElement(getElement(p)), 0L);
    }

    // ------------------------------------------------------------------- COMMANDS

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        switch (cmd.getName().toLowerCase()) {
            case "element" -> handleElement(sender, args);
            case "ability" -> handleAbility(sender, args);
            case "ability1" -> quick(sender, 1);
            case "ability2" -> quick(sender, 2);
            case "ability3" -> quick(sender, 3);
            case "trust" -> {
                if (sender instanceof Player p) trust.handle(p, args);
                else sender.sendMessage("Players only.");
            }
            case "halo" -> handleHalo(sender, args);
            case "abilities" -> handleAbilitiesInfo(sender, args);
            default -> { }
        }
        return true;
    }

    /** /a1 /a2 /a3 : silent (action bar only), perfect for keybinds. */
    private void quick(CommandSender sender, int slot) {
        if (sender instanceof Player p) useAbility(p, slot);
        else sender.sendMessage("Players only.");
    }

    private Player resolveTarget(CommandSender sender, String[] args, int idx) {
        if (args.length > idx) {
            Player t = Bukkit.getPlayerExact(args[idx]);
            if (t == null) sender.sendMessage(Component.text("Player not found: " + args[idx], NamedTextColor.RED));
            return t;
        }
        if (sender instanceof Player p) return p;
        sender.sendMessage("Console must name a player.");
        return null;
    }

    private void handleElement(CommandSender sender, String[] args) {
        if (!sender.hasPermission("elemental.admin")) {
            sender.sendMessage(Component.text("Only operators can use this command.", NamedTextColor.RED));
            return;
        }
        if (args.length == 0) {
            sender.sendMessage(Component.text("/element <fire|wind|water|earth|random|none> [player]", NamedTextColor.GRAY));
            sender.sendMessage(Component.text("/element give [player] [amount]  (Elemental Core)", NamedTextColor.GRAY));
            return;
        }

        String sub = args[0].toLowerCase();

        if (sub.equals("give")) {
            Player target = resolveTarget(sender, args, 1);
            if (target == null) return;
            int amount = 1;
            if (args.length >= 3) {
                try {
                    amount = Math.max(1, Math.min(64, Integer.parseInt(args[2])));
                } catch (NumberFormatException ex) {
                    sender.sendMessage(Component.text("Amount must be a number.", NamedTextColor.RED));
                    return;
                }
            }
            target.getInventory().addItem(core.create(amount))
                    .values().forEach(left -> target.getWorld().dropItemNaturally(target.getLocation(), left));
            sender.sendMessage(Component.text("Gave " + amount + " Elemental Core(s) to " + target.getName(), NamedTextColor.GRAY));
            return;
        }

        Player target = resolveTarget(sender, args, 1);
        if (target == null) return;

        Element el;
        switch (sub) {
            case "none", "off" -> el = null;
            case "random" -> el = randomElement(getElement(target));
            default -> {
                el = Element.fromString(sub);
                if (el == null) {
                    sender.sendMessage(Component.text("Unknown element. Use fire, wind, water, earth, random or none.", NamedTextColor.RED));
                    return;
                }
            }
        }

        if (el == null) {
            cancelRoll(target);
            setElement(target, null);
            target.sendMessage(Component.text("Your element was removed.", NamedTextColor.GRAY));
        } else {
            startRoll(target, el, 0L); // rolls, then lands on el
        }
        if (!sender.equals(target)) {
            sender.sendMessage(Component.text(target.getName() + " is now " + (el == null ? "elementless" : el.name()), NamedTextColor.GRAY));
        }
    }

    /** /abilities <element>: anyone can read an element's passive and abilities. */
    private void handleAbilitiesInfo(CommandSender sender, String[] args) {
        StringBuilder names = new StringBuilder();
        for (Element el : Element.values()) {
            if (names.length() > 0) names.append(", ");
            names.append(el.name().toLowerCase());
        }

        Element e = null;
        if (args.length >= 1) {
            e = Element.fromString(args[0]);
            if (e == null) {
                sender.sendMessage(Component.text("Unknown element. Try: " + names, NamedTextColor.RED));
                return;
            }
        } else if (sender instanceof Player p) {
            e = getElement(p);
        }
        if (e == null) {
            sender.sendMessage(Component.text("Usage: /abilities <element>   (" + names + ")", NamedTextColor.GRAY));
            return;
        }

        sender.sendMessage(Component.text("--- ", NamedTextColor.DARK_GRAY).append(e.display()).append(Component.text(" ---", NamedTextColor.DARK_GRAY)));
        sender.sendMessage(Component.text("Passive: " + e.passive(), NamedTextColor.GRAY));
        int i = 1;
        for (Abilities.Ability ab : abilities.list(e)) {
            sender.sendMessage(Component.text("[" + i + "] " + ab.name() + " (" + ab.cooldownSeconds() + "s) - " + ab.description(), NamedTextColor.GRAY));
            i++;
        }
    }

    /** /halo list | /halo <id|default> [player]   (operators only) */
    private void handleHalo(CommandSender sender, String[] args) {
        if (!sender.hasPermission("elemental.admin")) {
            sender.sendMessage(Component.text("Only operators can use this command.", NamedTextColor.RED));
            return;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("list")) {
            sender.sendMessage(Component.text("Halos:", NamedTextColor.GRAY));
            for (HaloStyle style : halos.all()) {
                sender.sendMessage(Component.text(" - " + style.id() + "  (" + style.displayName() + ")", NamedTextColor.GRAY));
            }
            sender.sendMessage(Component.text("/halo <id> [player]   or   /halo default [player]", NamedTextColor.GRAY));
            return;
        }
        Player target = resolveTarget(sender, args, 1);
        if (target == null) return;

        String id = args[0].toLowerCase();
        if (id.equals("default") || id.equals("none")) {
            target.getPersistentDataContainer().remove(haloKey);
            sender.sendMessage(Component.text(target.getName() + " is using their element's default halo.", NamedTextColor.GRAY));
            return;
        }
        HaloStyle style = halos.get(id);
        if (style == null) {
            sender.sendMessage(Component.text("Unknown halo. Use /halo list.", NamedTextColor.RED));
            return;
        }
        target.getPersistentDataContainer().set(haloKey, PersistentDataType.STRING, style.id());
        sender.sendMessage(Component.text(target.getName() + " now has the " + style.displayName() + " halo.", NamedTextColor.GRAY));
    }

    private void handleAbility(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Players only.");
            return;
        }
        Element e = getElement(p);
        if (args.length == 0) {
            if (e == null) {
                p.sendMessage(Component.text("You don't have an element yet.", NamedTextColor.RED));
                return;
            }
            p.sendMessage(Component.text("--- ", NamedTextColor.DARK_GRAY).append(e.display()).append(Component.text(" ---", NamedTextColor.DARK_GRAY)));
            p.sendMessage(Component.text("Passive: " + e.passive(), NamedTextColor.GRAY));
            int i = 1;
            for (Abilities.Ability ab : abilities.list(e)) {
                p.sendMessage(Component.text("[" + i + "] /a" + i + "  " + ab.name() + " (" + ab.cooldownSeconds() + "s) - " + ab.description(), NamedTextColor.GRAY));
                i++;
            }
            return;
        }
        try {
            useAbility(p, Integer.parseInt(args[0]));
        } catch (NumberFormatException ex) {
            p.sendMessage(Component.text("Usage: /ability <1|2|3>", NamedTextColor.RED));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        String name = cmd.getName().toLowerCase();
        if (name.equals("element")) {
            if (!sender.hasPermission("elemental.admin")) return List.of();
            if (args.length == 1) return filter(List.of("fire", "wind", "water", "earth", "random", "none", "give"), args[0]);
            if (args.length == 2) return null; // default: online player names
            if (args.length == 3 && args[0].equalsIgnoreCase("give")) return filter(List.of("1", "4", "16", "64"), args[2]);
        } else if (name.equals("ability") && args.length == 1) {
            return filter(List.of("1", "2", "3"), args[0]);
        } else if (name.equals("trust") && sender instanceof Player p) {
            return trust.tab(p, args);
        } else if (name.equals("abilities") && args.length == 1) {
            List<String> options = new ArrayList<>();
            for (Element el : Element.values()) options.add(el.name().toLowerCase());
            return filter(options, args[0]);
        } else if (name.equals("halo")) {
            if (!sender.hasPermission("elemental.admin")) return List.of();
            if (args.length == 1) {
                List<String> options = new ArrayList<>(List.of("list", "default"));
                for (HaloStyle style : halos.all()) options.add(style.id());
                return filter(options, args[0]);
            }
            if (args.length == 2) return null; // online player names
        }
        return List.of();
    }

    private static List<String> filter(List<String> options, String prefix) {
        return options.stream().filter(s -> s.startsWith(prefix.toLowerCase())).toList();
    }
}
