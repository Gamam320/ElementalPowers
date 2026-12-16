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
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityAirChangeEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.event.inventory.SmithItemEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.entity.HumanEntity;
import java.util.logging.Level;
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
import java.util.Arrays;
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
    private MythicWeapons mythic;
    private ResourcePackManager packs;
    private final Map<UUID, Long> rollStarted = new HashMap<>();

    /** the victim of the ability hit currently being applied (see markTrueDamage) */
    private volatile UUID trueTarget;
    private volatile boolean trueShield;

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

    // energy: bubbles (0..max) and the moment we last updated it, so it regenerates over time
    private final Map<UUID, Double> energy = new HashMap<>();
    private final Map<UUID, Long> energyStamp = new HashMap<>();
    private NamespacedKey energyKey;
    private NamespacedKey energyTimeKey;
    private NamespacedKey goldAbsorbKey;
    private NamespacedKey awakenedKey;
    /** the resource pack font that holds the custom bubble textures (assets/elementalpowers/font/bubbles.json) */
    private static final NamespacedKey BUBBLE_FONT = NamespacedKey.fromString("elementalpowers:bubbles");

    @Override
    public void onEnable() {
        saveDefaultConfig();
        elementKey = new NamespacedKey(this, "element");
        healthKey = new NamespacedKey(this, "earth_health");
        haloKey = new NamespacedKey(this, "halo");
        energyKey = new NamespacedKey(this, "energy");
        energyTimeKey = new NamespacedKey(this, "energy_time");
        goldAbsorbKey = new NamespacedKey(this, "gold_absorb");
        awakenedKey = new NamespacedKey(this, "halo_awakened");
        Fx.showOwnAbilityParticles = getConfig().getBoolean("show-own-ability-particles", false);
        halos = new Halos();
        modes = new Modes(this);
        lunge = new Lunge(this);
        abilities = new Abilities(this);
        core = new ElementCore(this);
        mythic = new MythicWeapons(this);
        packs = new ResourcePackManager(this);
        packs.prepare();
        registerLungeEvent();
        getLogger().info("ElementalPowers enabled on " + getServer().getVersion() + " (Paper API " + getServer().getBukkitVersion() + ")");
        core.registerRecipe();
        trust = new TrustManager(this);
        trust.load();

        getServer().getPluginManager().registerEvents(this, this);
        for (String name : List.of("element", "ability", "ability1", "ability2", "ability3", "abilities", "trust", "halo", "mythic")) {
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
                halos.render(p, e, p.getPersistentDataContainer().get(haloKey, PersistentDataType.STRING), height, isAwakened(p));
            }
        }, 20L, 2L);

        // Cooldown display (only sends a packet when it changed, or once every 1.5s to keep it on screen)
        getServer().getScheduler().runTaskTimer(this, this::updateCooldownUis, 20L, 2L);

        // Mythic weapons: effects of weapons that just sit in your inventory (invisibility, Strength, sunny hearts)
        getServer().getScheduler().runTaskTimer(this, () -> {
            long nowMs = System.currentTimeMillis();
            for (Player p : getServer().getOnlinePlayers()) {
                mythic.tick(p);
                // watchdog: a roll can never leave you stuck without abilities for more than ~20 seconds
                Long started = rollStarted.get(p.getUniqueId());
                if (started != null && rolling.containsKey(p.getUniqueId()) && nowMs - started > 20_000L) {
                    getLogger().warning("Roll for " + p.getName() + " took too long: finishing it now.");
                    finishRollNow(p);
                }
            }
        }, 40L, 20L);

        // Mythic weapons: ambient particles around the weapon in your hand
        getServer().getScheduler().runTaskTimer(this, () -> {
            for (Player p : getServer().getOnlinePlayers()) mythic.tickParticles(p);
        }, 40L, 3L);

        // Lunge: hand the enchantment back to spears whose cooldown is over
        getServer().getScheduler().runTaskTimer(this, () -> {
            for (Player p : getServer().getOnlinePlayers()) lunge.restoreDue(p);
        }, 40L, 20L);
    }

    // ------------------------------------------------------------ COOLDOWN UI

    private void updateCooldownUis() {
        if (!getConfig().getBoolean("energy-ui", true)) return;
        long now = System.currentTimeMillis();
        for (Player p : getServer().getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            Element e = getElement(p);
            if (e == null || rolling.containsKey(id)) continue;
            if (now < holdUntil.getOrDefault(id, 0L)) continue; // a message is being shown

            Component ui = buildEnergyUi(p, e, now);
            boolean same = ui.equals(lastUi.get(id));
            if (same && now - lastUiSent.getOrDefault(id, 0L) < 1500L) continue;

            p.sendActionBar(ui);
            lastUi.put(id, ui);
            lastUiSent.put(id, now);
        }
    }

    /** The font character for an element's bubble: element order x 4 + state (0 full, 1 partial, 2 empty). */
    private static char bubbleChar(Element e, int state) {
        return (char) (0xE000 + e.ordinal() * 4 + state);
    }

    /**
     * The energy display, pushed right toward the hunger bar:
     *
     *     ••••◦····  1(5) 2(5) 3s   Solis 2:41
     *
     * - ten small bubbles in your element's colour (one fills back every 8 seconds)
     * - each ability: its key and, in brackets, how much energy it costs.
     *     element colour = ready      red = not enough energy
     *     grey + a white countdown (3s) = you used that ability a moment ago, wait for it to reach 0
     * - ON / x3 appear beside abilities that are running (Life Steal, Solar, Ice Shards)
     * - holding a mythic weapon adds its name: its cost when ready, or its countdown (m:ss) when it isn't
     * - holding a Lunge spear adds L<seconds> while the lunge is on cooldown
     */
    private Component buildEnergyUi(Player p, Element e, long now) {
        Map<String, Long> cd = cooldowns.getOrDefault(p.getUniqueId(), Map.of());
        long[] flash = failFlash.get(p.getUniqueId());
        int offset = Math.max(0, getConfig().getInt("energy-ui-offset", 34));
        int bubbles = (int) maxEnergy();
        double have = getEnergy(p);

        TextComponent.Builder b = Component.text();
        b.append(Component.text(" ".repeat(offset)));

        int full = (int) Math.floor(have + 1e-9);
        double frac = have - full;
        // "custom" = your own bubble textures from the resource pack; "text" = plain symbols (works without a pack)
        boolean custom = "custom".equalsIgnoreCase(getConfig().getString("energy-bubble-style", "text"));
        for (int i = 0; i < bubbles; i++) {
            int state = i < full ? 0 : (i == full && frac > 0.12) ? 1 : 2; // 0 full, 1 partly filled, 2 empty
            if (custom) {
                b.append(Component.text(String.valueOf(bubbleChar(e, state)), NamedTextColor.WHITE).font(BUBBLE_FONT));
            } else if (state == 0) {
                b.append(Component.text("\u2022", e.color()));
            } else if (state == 1) {
                b.append(Component.text("\u25E6", e.color()));
            } else {
                b.append(Component.text("\u00B7", NamedTextColor.DARK_GRAY));
            }
        }
        b.append(Component.text(" "));

        List<Abilities.Ability> list = abilities.list(e);
        for (int i = 0; i < list.size(); i++) {
            Abilities.Ability ab = list.get(i);
            long delay = Math.max(0L, cd.getOrDefault(ab.name(), 0L) - now);
            boolean affordable = have + 1e-6 >= ab.cost();
            boolean flashing = flash != null && flash[0] == i + 1 && now < flash[1];

            TextColor tokenColor = (flashing || !affordable) ? NamedTextColor.RED
                    : delay > 0 ? NamedTextColor.GRAY
                    : e.color();
            b.append(Component.text((i + 1) + "(" + fmt(ab.cost()) + ")", tokenColor));

            String active = modes.activeLabel(p, ab.name());
            if (active != null) {
                b.append(Component.text(" " + active, e.color(), TextDecoration.BOLD));
            } else if (delay > 0) {
                // the countdown pops up next to it: 5s, 4s, 3s ...
                b.append(Component.text(" " + (int) Math.ceil(delay / 1000.0) + "s", NamedTextColor.WHITE, TextDecoration.BOLD));
            }
            if (i < list.size() - 1) b.append(Component.text(" "));
        }

        MythicWeapons.Weapon held = mythic.weaponOf(p.getInventory().getItemInMainHand());
        if (held != null && held != MythicWeapons.Weapon.ZEPHYR) {
            long left = Math.max(0L, cd.getOrDefault("mythic:" + held.id, 0L) - now);
            b.append(Component.text("  "));
            if (left > 0) {
                b.append(Component.text(held.shortName + " ", NamedTextColor.GRAY));
                b.append(Component.text(mmss((long) Math.ceil(left / 1000.0)), NamedTextColor.WHITE, TextDecoration.BOLD));
            } else {
                b.append(Component.text(held.shortName + "(" + fmt(mythic.cost(held)) + ")", held.color));
            }
        }

        Integer lungeLeft = lunge.secondsLeft(p);
        if (lungeLeft != null && lungeLeft > 0) {
            b.append(Component.text("  L", NamedTextColor.GRAY));
            b.append(Component.text(String.valueOf(lungeLeft), NamedTextColor.WHITE, TextDecoration.BOLD));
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
            saveEnergy(p);
            mythic.forget(p);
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

    // ---- halo awakening ------------------------------------------------------------------------
    // A halo can be "awakened". Right now only operators can do it (/halo awaken [player]); the day an awakening item
    // exists, it only has to call setAwakened(player, true). Awakened halos get a second ring automatically, and any
    // halo can look at HaloContext#awakened to add its own flourish.

    public boolean isAwakened(Player p) {
        return p.getPersistentDataContainer().has(awakenedKey, PersistentDataType.BYTE);
    }

    public void setAwakened(Player p, boolean awakened) {
        if (awakened) p.getPersistentDataContainer().set(awakenedKey, PersistentDataType.BYTE, (byte) 1);
        else p.getPersistentDataContainer().remove(awakenedKey);
    }

    boolean isRolling(Player p) {
        return rolling.containsKey(p.getUniqueId());
    }

    MythicWeapons mythic() {
        return mythic;
    }

    private static String mmss(long seconds) {
        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }

    /** Mythic weapon check: is its cooldown over and is there enough energy? Always tells the player why not. */
    boolean weaponReady(Player p, String key, String name, double cost) {
        Map<String, Long> cd = cooldowns.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>());
        long left = cd.getOrDefault(key, 0L) - System.currentTimeMillis();
        if (left > 0) {
            say(p, Component.text(name + " ready in " + mmss((long) Math.ceil(left / 1000.0)), NamedTextColor.RED));
            return false;
        }
        if (cost > 0 && getEnergy(p) + 1e-6 < cost) {
            say(p, Component.text("Not enough energy for " + name + " (" + fmt(cost) + " needed)", NamedTextColor.RED));
            return false;
        }
        return true;
    }

    /** Charges the energy and starts the cooldown (0 = none) after a mythic weapon was actually used. */
    void weaponUsed(Player p, String key, double cost, int cooldownSeconds) {
        Map<String, Long> cd = cooldowns.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>());
        if (cooldownSeconds > 0) cd.put(key, System.currentTimeMillis() + cooldownSeconds * 1000L);
        if (cost > 0) spendEnergy(p, cost);
        halos.pulse(p);
        lastUi.remove(p.getUniqueId());
    }

    private void debug(String message) {
        if (getConfig().getBoolean("debug", false)) getLogger().info("[debug] " + message);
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
        rollStarted.put(id, System.currentTimeMillis());
        lastUi.remove(id);

        // normal rolls never show the mythic Gold; a Gold Core roll cycles through everything
        Element[] order = target.mythic() ? Element.values() : Element.rollable();
        int frames = ROLL_GAPS.length;
        // pick the starting element so the LAST frame shown is the target
        int startIdx = Math.floorMod(Arrays.asList(order).indexOf(target) - (frames - 1), order.length);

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
                        p.showTitle(Title.title(shown.display().decorate(TextDecoration.BOLD), rollSubtitle(shown, order),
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
    private Component rollSubtitle(Element current, Element[] order) {
        int i = Arrays.asList(order).indexOf(current);
        Element before = order[Math.floorMod(i - 1, order.length)];
        Element after = order[(i + 1) % order.length];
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

    // ------------------------------------------------------------------ ENERGY
    // One energy bar (10 bubbles). Each ability spends some; one bubble comes back every 8 seconds.

    private double maxEnergy() {
        return Math.max(1, getConfig().getInt("energy.max-bubbles", 10));
    }

    private double secondsPerBubble() {
        return Math.max(0.5, getConfig().getDouble("energy.seconds-per-bubble", 8.0));
    }

    /** Your energy right now in bubbles (0 to max), including what has regenerated since we last looked. */
    double getEnergy(Player p) {
        UUID id = p.getUniqueId();
        long now = System.currentTimeMillis();
        double cur = energy.getOrDefault(id, maxEnergy());
        long last = energyStamp.getOrDefault(id, now);
        cur = Math.min(maxEnergy(), cur + (now - last) / 1000.0 / secondsPerBubble());
        energy.put(id, cur);
        energyStamp.put(id, now);
        return cur;
    }

    private void spendEnergy(Player p, double amount) {
        double cur = getEnergy(p);
        energy.put(p.getUniqueId(), Math.max(0.0, cur - amount));
    }

    /** Energy is kept on the player, and time spent offline counts as regeneration (so logging out doesn't refill it). */
    private void loadEnergy(Player p) {
        UUID id = p.getUniqueId();
        Double stored = p.getPersistentDataContainer().get(energyKey, PersistentDataType.DOUBLE);
        Long when = p.getPersistentDataContainer().get(energyTimeKey, PersistentDataType.LONG);
        if (stored != null && when != null) {
            energy.put(id, stored);
            energyStamp.put(id, when);
        } else {
            energy.put(id, maxEnergy());
            energyStamp.put(id, System.currentTimeMillis());
        }
    }

    private void saveEnergy(Player p) {
        double cur = getEnergy(p);
        p.getPersistentDataContainer().set(energyKey, PersistentDataType.DOUBLE, cur);
        p.getPersistentDataContainer().set(energyTimeKey, PersistentDataType.LONG, System.currentTimeMillis());
    }

    private static String fmt(double bubbles) {
        return bubbles == Math.floor(bubbles) ? String.valueOf((int) bubbles) : String.format("%.1f", bubbles);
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

    /**
     * Random element, never the one passed in (pass null for "any") and never a mythic one.
     * Elements have weights (config: element-weights.<name>, default 1). Lightning defaults to 0.25, so it comes up
     * about a quarter as often as any single other element.
     */
    private Element randomElement(Element exclude) {
        List<Element> pool = new ArrayList<>(List.of(Element.rollable()));
        if (exclude != null) pool.remove(exclude);

        double total = 0;
        double[] weights = new double[pool.size()];
        for (int i = 0; i < pool.size(); i++) {
            Element e = pool.get(i);
            double fallback = e == Element.LIGHTNING ? 0.25 : 1.0;
            weights[i] = Math.max(0.0, getConfig().getDouble("element-weights." + e.name().toLowerCase(), fallback));
            total += weights[i];
        }
        if (total <= 0) return pool.get(ThreadLocalRandom.current().nextInt(pool.size()));

        double roll = ThreadLocalRandom.current().nextDouble() * total;
        for (int i = 0; i < pool.size(); i++) {
            roll -= weights[i];
            if (roll < 0) return pool.get(i);
        }
        return pool.get(pool.size() - 1);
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
            case LIGHTNING -> giveInfinite(p, PotionEffectType.SPEED);
            case GOLD -> { // Gilded Skin: absorption hearts that keep coming back (up to 5)
                Absorption.ensure(p, goldAbsorbKey, 10.0); // raise the cap first, otherwise the hearts never appear
                double absorption = p.getAbsorptionAmount();
                if (absorption < 10.0) p.setAbsorptionAmount(Math.min(10.0, absorption + 4.0));
            }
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
        Absorption.remove(p, goldAbsorbKey);
        for (PotionEffectType t : List.of(PotionEffectType.FIRE_RESISTANCE, PotionEffectType.DOLPHINS_GRACE, PotionEffectType.SPEED)) {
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
        if (rolling.containsKey(p.getUniqueId())) {
            debug(p.getName() + " used ability " + slot + " but is still rolling an element");
            return; // still rolling an element
        }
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

        // Still in the short repeat delay for this same ability: do nothing at all (the display shows the timer).
        if (now < cd.getOrDefault(ab.name(), 0L)) return;

        // Not enough energy: flash that ability red and stop.
        if (getEnergy(p) + 1e-6 < ab.cost()) {
            failFlash.put(id, new long[]{slot, now + 1000L});
            lastUi.remove(id);
            return;
        }

        boolean used;
        try {
            used = ab.action().test(p);
        } catch (Throwable t) {
            getLogger().log(Level.SEVERE, "Ability " + ab.name() + " failed for " + p.getName() + " (please send this to the plugin author)", t);
            say(p, Component.text(ab.name() + " hit an error. Tell an admin (see the console).", NamedTextColor.RED));
            return;
        }
        debug(p.getName() + " used " + ab.name() + " -> " + (used ? "ok" : "no target"));
        if (used) {
            cd.put(ab.name(), now + ab.cooldownSeconds() * 1000L);
            spendEnergy(p, ab.cost());
            halos.pulse(p); // the halo flares for a moment
        } else {
            failFlash.put(id, new long[]{slot, now + 1000L}); // e.g. grapple missed: costs nothing
        }
        lastUi.remove(id); // refresh the display on the next tick
    }

    /** True if the player can't use this ability right now: still in its repeat delay, or not enough energy. */
    private boolean onCooldown(Player p, Element e, int slot) {
        Abilities.Ability ab = abilities.get(e, slot);
        if (ab == null) return false;
        Map<String, Long> cd = cooldowns.get(p.getUniqueId());
        if (cd != null && System.currentTimeMillis() < cd.getOrDefault(ab.name(), 0L)) return true;
        return getEnergy(p) + 1e-6 < ab.cost();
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
        loadEnergy(p);
        getServer().getScheduler().runTaskLater(this, () -> {
            if (p.isOnline()) packs.send(p);
        }, 20L);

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
        saveEnergy(ev.getPlayer());
        mythic.forget(ev.getPlayer());
        lunge.forget(ev.getPlayer().getUniqueId());
        energy.remove(ev.getPlayer().getUniqueId());
        energyStamp.remove(ev.getPlayer().getUniqueId());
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
        // Lightning's Conductor passive: immune to lightning damage
        if (ev.getCause() == EntityDamageEvent.DamageCause.LIGHTNING
                && ev.getEntity() instanceof Player p
                && getElement(p) == Element.LIGHTNING) {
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

    // ------------------------------------------------- NETHERITE GEAR CAN'T BE CRAFTED
    // Smithing is the only way to make netherite gear. Swords, axes, spears and ALL armor are blocked;
    // pickaxes, shovels and hoes still work.

    private static boolean blockedNetherite(Material m) {
        String n = m.name();
        if (!n.startsWith("NETHERITE_")) return false;
        return n.endsWith("_SWORD") || n.endsWith("_AXE") || n.endsWith("_SPEAR") || n.endsWith("_HELMET")
                || n.endsWith("_CHESTPLATE") || n.endsWith("_LEGGINGS") || n.endsWith("_BOOTS") || n.endsWith("_ARMOR");
    }

    @EventHandler(ignoreCancelled = true)
    public void onSmithingPrepare(PrepareSmithingEvent ev) {
        if (!getConfig().getBoolean("block-netherite-crafting", true)) return;
        ItemStack result = ev.getResult();
        if (result == null || !blockedNetherite(result.getType())) return;
        ev.setResult(null);
        for (HumanEntity viewer : ev.getViewers()) {
            if (viewer instanceof Player pl) say(pl, Component.text("Netherite weapons and armor can't be crafted here.", NamedTextColor.RED));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSmithingTake(SmithItemEvent ev) {
        if (!getConfig().getBoolean("block-netherite-crafting", true)) return;
        ItemStack result = ev.getCurrentItem();
        if (result != null && blockedNetherite(result.getType())) ev.setCancelled(true);
    }

    // ------------------------------------------------------------------ MACES CAN'T BE CRAFTED

    @EventHandler(ignoreCancelled = true)
    public void onCraftPrepare(PrepareItemCraftEvent ev) {
        if (!getConfig().getBoolean("block-mace-crafting", true)) return;
        ItemStack result = ev.getInventory().getResult();
        if (result != null && result.getType() == Material.MACE) ev.getInventory().setResult(null);
    }

    @EventHandler(ignoreCancelled = true)
    public void onCraftTake(CraftItemEvent ev) {
        if (!getConfig().getBoolean("block-mace-crafting", true)) return;
        ItemStack result = ev.getCurrentItem();
        if (result != null && result.getType() == Material.MACE) {
            ev.setCancelled(true);
            if (ev.getWhoClicked() instanceof Player pl) say(pl, Component.text("Maces can't be crafted here.", NamedTextColor.RED));
        }
    }

    // ------------------------------------------------------------ RESOURCE PACK + LUNGE EVENT

    @EventHandler
    public void onPackStatus(PlayerResourcePackStatusEvent ev) {
        packs.onStatus(ev);
    }

    /**
     * Paper 26.3 and newer fire EntityLungeEvent for spear lunges. It's looked up by name so the plugin still loads
     * on older servers (which fall back to the swing-based limiter in Lunge).
     */
    private void registerLungeEvent() {
        try {
            Class<? extends Event> type = Class.forName("io.papermc.paper.event.entity.EntityLungeEvent").asSubclass(Event.class);
            getServer().getPluginManager().registerEvent(type, this, EventPriority.HIGH, (listener, event) -> {
                if (event instanceof EntityEvent ee && ee.getEntity() instanceof Player p && event instanceof Cancellable c) {
                    lunge.onLungeEvent(p, c);
                }
            }, this, false);
            lunge.setEventMode(true);
            getLogger().info("Lunge cooldown: using the server's lunge event.");
        } catch (ClassNotFoundException | ClassCastException ex) {
            getLogger().info("Lunge cooldown: this server has no lunge event, using the swing-based fallback.");
        }
    }

    // ------------------------------------------------------------- MYTHIC WEAPONS

    @EventHandler(priority = EventPriority.HIGH)
    public void onMythicUse(PlayerInteractEvent ev) {
        mythic.onUse(ev);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMythicHit(EntityDamageByEntityEvent ev) {
        mythic.onHit(ev);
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
    /** Records the attack charge before Minecraft resets it (Solar needs fully charged hits). */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreAttack(io.papermc.paper.event.player.PrePlayerAttackEntityEvent ev) {
        modes.preAttack(ev);
    }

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
        if (ev.getAnimationType() == org.bukkit.event.player.PlayerAnimationType.ARM_SWING) {
            lunge.onSwing(ev.getPlayer());
            mythic.onSwing(ev.getPlayer()); // swing trail for mythic weapons
        }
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

    /** Right-click an Elemental Core to reroll your element. */
    @EventHandler
    public void onUseCore(PlayerInteractEvent ev) {
        if (ev.getAction() != Action.RIGHT_CLICK_AIR && ev.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        boolean gold = core.isGoldCore(ev.getItem());
        if (!gold && !core.isCore(ev.getItem())) return;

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
        if (gold ? !core.isGoldCore(inHand) : !core.isCore(inHand)) return;

        Element current = getElement(p);
        if (gold && current == Element.GOLD) {
            say(p, Component.text("You are already Gold.", NamedTextColor.GOLD));
            return;
        }
        if (!gold && current == Element.GOLD) {
            say(p, Component.text("Your mythic element can't be rerolled.", NamedTextColor.GOLD));
            return;
        }
        if (inHand.getAmount() <= 1) p.getInventory().setItem(hand, null);
        else inHand.setAmount(inHand.getAmount() - 1);

        startRoll(p, gold ? Element.GOLD : randomElement(current), 0L);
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
            case "mythic" -> handleMythic(sender, args);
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
            sender.sendMessage(Component.text("/element <element|random|none> [player]   (elements: " + elementNames() + ")", NamedTextColor.GRAY));
            sender.sendMessage(Component.text("/element give [player] [amount]      Elemental Core", NamedTextColor.GRAY));
            sender.sendMessage(Component.text("/element givegold [player] [amount]  Gold Core (mythic)", NamedTextColor.GRAY));
            return;
        }

        String sub = args[0].toLowerCase();

        if (sub.equals("give") || sub.equals("givegold")) {
            boolean gold = sub.equals("givegold");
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
            target.getInventory().addItem(gold ? core.createGold(amount) : core.create(amount))
                    .values().forEach(left -> target.getWorld().dropItemNaturally(target.getLocation(), left));
            sender.sendMessage(Component.text("Gave " + amount + (gold ? " Gold Core(s) to " : " Elemental Core(s) to ") + target.getName(), NamedTextColor.GRAY));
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
                    sender.sendMessage(Component.text("Unknown element. Use " + elementNames() + ", random or none.", NamedTextColor.RED));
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

    private static String elementNames() {
        StringBuilder names = new StringBuilder();
        for (Element el : Element.values()) {
            if (names.length() > 0) names.append(", ");
            names.append(el.name().toLowerCase());
        }
        return names.toString();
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
            sender.sendMessage(Component.text("[" + i + "] " + ab.name() + " (" + fmt(ab.cost()) + " energy, " + ab.cooldownSeconds() + "s repeat delay) - " + ab.description(), NamedTextColor.GRAY));
            i++;
        }
    }

    /** /mythic list | /mythic give <weapon> [player] [replace]   (operators only) */
    private void handleMythic(CommandSender sender, String[] args) {
        if (!sender.hasPermission("elemental.admin")) {
            sender.sendMessage(Component.text("Only operators can use this command.", NamedTextColor.RED));
            return;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("list") || args[0].equalsIgnoreCase("where")) {
            sender.sendMessage(Component.text("Mythic weapons (only one of each exists):", NamedTextColor.GRAY));
            for (MythicWeapons.Weapon w : MythicWeapons.Weapon.values()) {
                sender.sendMessage(Component.text(" - " + w.id + "  (" + w.displayName + ")  " + mythic.statusOf(w), w.color));
            }
            sender.sendMessage(Component.text("/mythic give <weapon> [player] [replace]", NamedTextColor.GRAY));
            return;
        }
        if (!args[0].equalsIgnoreCase("give") || args.length < 2) {
            sender.sendMessage(Component.text("Usage: /mythic give <weapon> [player] [replace]", NamedTextColor.RED));
            return;
        }
        MythicWeapons.Weapon w = MythicWeapons.Weapon.byId(args[1]);
        if (w == null) {
            sender.sendMessage(Component.text("Unknown weapon. Use /mythic list.", NamedTextColor.RED));
            return;
        }
        boolean replace = false;
        String playerName = null;
        for (int i = 2; i < args.length; i++) {
            if (args[i].equalsIgnoreCase("replace")) replace = true;
            else playerName = args[i];
        }
        Player target;
        if (playerName != null) {
            target = Bukkit.getPlayerExact(playerName);
            if (target == null) {
                sender.sendMessage(Component.text("Player not found: " + playerName, NamedTextColor.RED));
                return;
            }
        } else if (sender instanceof Player self) {
            target = self;
        } else {
            sender.sendMessage("Console must name a player.");
            return;
        }

        ItemStack item = mythic.issue(w, replace, target);
        if (item == null) {
            sender.sendMessage(Component.text(w.displayName + " already exists (" + mythic.statusOf(w) + "). Use /mythic give "
                    + w.id + " <player> replace to make a new one and void the old copy.", NamedTextColor.RED));
            return;
        }
        target.getInventory().addItem(item).values().forEach(left -> target.getWorld().dropItemNaturally(target.getLocation(), left));
        sender.sendMessage(Component.text("Gave " + w.displayName + " to " + target.getName() + (replace ? " (old copy voided)" : ""), NamedTextColor.GRAY));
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
            sender.sendMessage(Component.text("/halo <id> [player]   /halo default [player]   /halo awaken|unawaken [player]", NamedTextColor.GRAY));
            return;
        }
        if (args[0].equalsIgnoreCase("awaken") || args[0].equalsIgnoreCase("unawaken")) {
            Player who = resolveTarget(sender, args, 1);
            if (who == null) return;
            boolean on = args[0].equalsIgnoreCase("awaken");
            setAwakened(who, on);
            sender.sendMessage(Component.text(who.getName() + "'s halo is " + (on ? "awakened." : "no longer awakened."), NamedTextColor.GRAY));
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

    /** /ability info: shows exactly why an ability would or wouldn't work right now. */
    private void showInfo(Player p) {
        Element e = getElement(p);
        long now = System.currentTimeMillis();
        p.sendMessage(Component.text("--- ability info ---", NamedTextColor.DARK_GRAY));
        p.sendMessage(Component.text("Element: " + (e == null ? "none" : e.displayName())
                + (rolling.containsKey(p.getUniqueId()) ? "   (still rolling: abilities are locked until it lands)" : ""), NamedTextColor.GRAY));
        p.sendMessage(Component.text("Energy: " + String.format("%.1f", getEnergy(p)) + " / " + (int) maxEnergy() + " bubbles", NamedTextColor.GRAY));
        if (e != null) {
            Map<String, Long> cd = cooldowns.getOrDefault(p.getUniqueId(), Map.of());
            int i = 1;
            for (Abilities.Ability ab : abilities.list(e)) {
                long delay = Math.max(0L, cd.getOrDefault(ab.name(), 0L) - now);
                String state = delay > 0 ? "waiting " + (int) Math.ceil(delay / 1000.0) + "s"
                        : getEnergy(p) + 1e-6 < ab.cost() ? "not enough energy" : "READY";
                p.sendMessage(Component.text("  /a" + i + "  " + ab.name() + "  cost " + fmt(ab.cost()) + "  " + state, NamedTextColor.GRAY));
                i++;
            }
        }
        p.sendMessage(Component.text("Use abilities with /a1 /a2 /a3 (bind them to keys with a command-keybind mod). "
                + "Mythic weapons: Shift + right-click.", NamedTextColor.GRAY));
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
                p.sendMessage(Component.text("[" + i + "] /a" + i + "  " + ab.name() + " (" + fmt(ab.cost()) + " energy, " + ab.cooldownSeconds() + "s repeat delay) - " + ab.description(), NamedTextColor.GRAY));
                i++;
            }
            return;
        }
        if (args[0].equalsIgnoreCase("info")) {
            showInfo(p);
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
            if (args.length == 1) {
                List<String> options = new ArrayList<>();
                for (Element el : Element.values()) options.add(el.name().toLowerCase());
                options.addAll(List.of("random", "none", "give", "givegold"));
                return filter(options, args[0]);
            }
            if (args.length == 2) return null; // default: online player names
            if (args.length == 3 && (args[0].equalsIgnoreCase("give") || args[0].equalsIgnoreCase("givegold"))) return filter(List.of("1", "4", "16", "64"), args[2]);
        } else if (name.equals("ability") && args.length == 1) {
            return filter(List.of("1", "2", "3", "info"), args[0]);
        } else if (name.equals("trust") && sender instanceof Player p) {
            return trust.tab(p, args);
        } else if (name.equals("abilities") && args.length == 1) {
            List<String> options = new ArrayList<>();
            for (Element el : Element.values()) options.add(el.name().toLowerCase());
            return filter(options, args[0]);
        } else if (name.equals("mythic")) {
            if (!sender.hasPermission("elemental.admin")) return List.of();
            if (args.length == 1) return filter(List.of("list", "give"), args[0]);
            if (args.length == 2 && args[0].equalsIgnoreCase("give")) {
                List<String> ids = new ArrayList<>();
                for (MythicWeapons.Weapon w : MythicWeapons.Weapon.values()) ids.add(w.id);
                return filter(ids, args[1]);
            }
            if (args.length >= 3 && args[0].equalsIgnoreCase("give")) {
                List<String> options = new ArrayList<>(List.of("replace"));
                for (Player online : getServer().getOnlinePlayers()) options.add(online.getName());
                return filter(options, args[args.length - 1]);
            }
        } else if (name.equals("halo")) {
            if (!sender.hasPermission("elemental.admin")) return List.of();
            if (args.length == 1) {
                List<String> options = new ArrayList<>(List.of("list", "default", "awaken", "unawaken"));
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
