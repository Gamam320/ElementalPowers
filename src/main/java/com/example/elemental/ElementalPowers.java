package com.example.elemental;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.TextComponent;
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
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.block.BlockPlaceEvent;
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
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public final class ElementalPowers extends JavaPlugin implements Listener, TabExecutor {

    private NamespacedKey elementKey;
    private NamespacedKey healthKey;
    private Abilities abilities;
    private ElementCore core;
    private TrustManager trust;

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
        abilities = new Abilities(this);
        core = new ElementCore(this);
        core.registerRecipe();
        trust = new TrustManager(this);
        trust.load();

        getServer().getPluginManager().registerEvents(this, this);
        for (String name : List.of("element", "ability", "ability1", "ability2", "ability3", "trust")) {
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

        // Element aura: ALWAYS on for everyone with an element, except while invisible.
        getServer().getScheduler().runTaskTimer(this, () -> {
            for (Player p : getServer().getOnlinePlayers()) {
                Element e = getElement(p);
                if (e != null && !rolling.containsKey(p.getUniqueId())) abilities.aura(p, e);
            }
        }, 20L, 2L);

        // Cooldown display (only sends a packet when it changed, or once every 1.5s to keep it on screen)
        getServer().getScheduler().runTaskTimer(this, this::updateCooldownUis, 20L, 2L);
    }

    // ------------------------------------------------------------ COOLDOWN UI

    private void updateCooldownUis() {
        if (!getConfig().getBoolean("cooldown-ui", true)) return;
        long now = System.currentTimeMillis();
        for (Player p : getServer().getOnlinePlayers()) {
            Element e = getElement(p);
            if (e == null) continue;
            UUID id = p.getUniqueId();
            if (rolling.containsKey(id)) continue; // roll animation in progress
            if (now < holdUntil.getOrDefault(id, 0L)) continue; // a message is being shown

            Component ui = buildCooldownUi(p, e, now);
            boolean same = ui.equals(lastUi.get(id));
            if (same && now - lastUiSent.getOrDefault(id, 0L) < 1500L) continue;

            p.sendActionBar(ui);
            lastUi.put(id, ui);
            lastUiSent.put(id, now);
        }
    }

    /**
     * Small bar per ability in the element's colour, e.g.  1 ▲▲▲▲▲   2 ▲▲▲··  9s   3 ▲····  13s
     * Filled symbols = how much of the cooldown has passed. Pushed right with leading spaces so it sits
     * above the hunger bar (action bars are centred, so spaces on the left shift it right).
     */
    private Component buildCooldownUi(Player p, Element e, long now) {
        Map<String, Long> cd = cooldowns.getOrDefault(p.getUniqueId(), Map.of());
        long[] flash = failFlash.get(p.getUniqueId());
        int offset = Math.max(0, getConfig().getInt("cooldown-ui-offset", 24));

        TextComponent.Builder b = Component.text();
        b.append(Component.text(" ".repeat(offset)));

        List<Abilities.Ability> list = abilities.list(e);
        for (int i = 0; i < list.size(); i++) {
            Abilities.Ability ab = list.get(i);
            long remain = Math.max(0L, cd.getOrDefault(ab.name(), 0L) - now);
            boolean ready = remain == 0L;
            boolean flashing = flash != null && flash[0] == i + 1 && now < flash[1];

            int segments = 5;
            int filled = ready ? segments
                    : (int) Math.floor((1.0 - remain / (ab.cooldownSeconds() * 1000.0)) * segments);
            filled = Math.max(0, Math.min(segments, filled));

            NamedTextColor numColor = flashing ? NamedTextColor.RED : (ready ? e.color() : NamedTextColor.GRAY);
            b.append(Component.text((i + 1) + " ", numColor));
            b.append(Component.text(e.glyph().repeat(filled), e.color()));
            b.append(Component.text("\u00B7".repeat(segments - filled), NamedTextColor.DARK_GRAY));
            if (!ready) {
                b.append(Component.text(" " + (int) Math.ceil(remain / 1000.0) + "s", NamedTextColor.GRAY));
            }
            if (i < list.size() - 1) b.append(Component.text("   "));
        }
        return b.build();
    }

    /** Shows a short message on the action bar and keeps the cooldown UI from overwriting it for 1.5s. */
    private void say(Player p, Component message) {
        p.sendActionBar(message);
        holdUntil.put(p.getUniqueId(), System.currentTimeMillis() + 1500L);
        lastUi.remove(p.getUniqueId());
    }

    @Override
    public void onDisable() {
        // anyone mid-roll gets their element right now so nothing is lost
        for (Player p : getServer().getOnlinePlayers()) finishRollNow(p);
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

    private Component rollSubtitle(Element current) {
        TextComponent.Builder b = Component.text();
        Element[] all = Element.values();
        for (int i = 0; i < all.length; i++) {
            Element e = all[i];
            b.append(e == current
                    ? Component.text(e.displayName(), e.color(), TextDecoration.BOLD)
                    : Component.text(e.displayName(), NamedTextColor.DARK_GRAY));
            if (i < all.length - 1) b.append(Component.text("   "));
        }
        return b.build();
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
        UUID id = ev.getPlayer().getUniqueId();
        cooldowns.remove(id);
        lastReroll.remove(id);
        lastUi.remove(id);
        lastUiSent.remove(id);
        holdUntil.remove(id);
        failFlash.remove(id);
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
                && ThreadLocalRandom.current().nextDouble() < getConfig().getDouble("ignite-chance", 0.30)) {
            target.setFireTicks(100);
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
        }
        return List.of();
    }

    private static List<String> filter(List<String> options, String prefix) {
        return options.stream().filter(s -> s.startsWith(prefix.toLowerCase())).toList();
    }
}
