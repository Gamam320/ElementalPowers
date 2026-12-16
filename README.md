# ElementalPowers (Paper 1.21.11)

Ten elements, each with a passive, abilities, a halo above your head and an energy bar.

## Build
Requires JDK 21 and Maven (`mvn package`), or push to GitHub and let the included workflow build it
(Actions tab -> latest run -> Artifacts). Put `ElementalPowers.jar` in your server's `plugins/` folder.

## How it works
- **Random element on join** with a slot-machine style roll that slows down and lands on your element. Gold (mythic) is never rolled, and Lightning is rarer than the rest (weight 0.25, about 3% of rolls; change it under `element-weights:` in config.yml).
- **Operators only:** `/element <element|random|none> [player]`, `/element give [player] [amount]` (Elemental Core),
  `/element givegold [player] [amount]` (Gold Core), `/halo list`, `/halo <id|default> [player]`.
- **Abilities (everyone):** `/a1`, `/a2`, `/a3` (or `/ability <n>`). Bind them to keys with a command-keybind mod. There is no off-hand / swap-key activation.
- **`/abilities <element>`** (everyone): lists an element's passive, abilities, energy cost and repeat delay.
- **Elemental Core:** craftable. Right-click to reroll to a different (non-mythic) element.
  Diamond Block / Netherite Ingot / Diamond Block, Heart of Sea / Nether Star / Totem of Undying, Diamond Block / Netherite Ingot / Diamond Block.
- **Gold Core (mythic):** not craftable. An operator gives it with `/element givegold <player>`. Right-click to become Gold.
  Gold players can't use the normal Elemental Core (their element can't be rerolled).
- **Trust:** `/trust request|accept|deny|remove|list`. Trusted players are ignored by each other's abilities.
- **Spear Lunge cooldown:** 20 seconds (`lunge-cooldown-seconds`).

## Energy (replaces long cooldowns)
You have a bar of 10 bubbles, shown on the action bar in your element's colour next to the hunger bar:
`••••◦····  1(5) 2(5)`. One bubble regenerates every 8 seconds. Each ability costs energy: the bar split by how many abilities
your element has, rounded up (2 abilities = 5 bubbles each, 3 abilities = 4 each). `1(5)` means ability 1 costs 5 bubbles. When you use an ability a white countdown appears next to it (`1(5) 4s`) until you can use it again.
Element colour = usable, red = not enough energy, grey + seconds = you used that ability moments ago: the same ability can't be
repeated for at least 5 seconds. Energy is saved when you log out and keeps regenerating while you're away.
Everything is in `config.yml` under `energy:` and `cooldowns:`.
The bubbles can use your own textures: see "Custom bubble textures" below.

## Elements
| Element | Passive | Abilities |
|---|---|---|
| Fire | Fire resistance; 15% chance to ignite what you hit | Explosion, Flame Bolt |
| Wind | No fall damage | Dash (~33 blocks, hold S to stop), Wind Palm, Cyclone |
| Water | Dolphin's Grace | Water Jet, Tidal Wave |
| Earth | +2 hearts | Photosynthesis, Grapple, Quake (disables shields, hits through them) |
| Dark | Clarity: immune to blindness and darkness | Void, Life Steal |
| Light | Clarity: immune to blindness and darkness | Flare, Solar |
| Acid | Immune to all negative potion effects | Acid Burst (Poison III), Poison Cloud (Poison III) |
| Ice | Shift + right-click boots = Frost Walker II | Freeze, Ice Shards (loads 3, each left-click fires one) |
| Lightning | Conductor: immune to lightning, permanent Speed I | Lightning Strike, Chain Lightning, Static Burst |
| Gold (mythic) | Gilded Skin: absorption hearts that regenerate (up to 5) | Midas Touch (5 hearts), Gilded Barrier (10 absorption hearts), Golden Nova (6 hearts); costs 3 energy each |

## Halos
Everyone with an element has a halo above their head: a ring of evenly spaced, same-size particles in the element's colours
(Fire has flames on it, Water sheds droplets). It doubles in density for a moment when you use an ability. Only operators can change halos: `/halo <id> [player]`. Special halos (not tied to an element): `akayourstruly` (purple, pink, blue, white), `redblack`, `bluepink`.

### Adding a new halo
1. Copy `FireHalo.java`, rename it, change `id()`, `displayName()` and the colours passed to `dustRing()`.
2. Register it in the `Halos` constructor: `register(new MyHalo());` (or `registerDefault(Element.X, new MyHalo())`).
3. Pick it in game with `/halo <id>`.

## Details
- **Damage ignores armor, enchantments (Protection etc.) and the Resistance effect.** Creative-mode players are still immune.
- **Freeze** locks a player for 4 seconds: no moving, turning the camera, elytra, riptide, lunge, pearls, placing blocks or item use.
  The only thing a frozen player can do is eat.
- **Particles:** you don't see your own ability particles (`show-own-ability-particles: true` to change that); everyone else does.

## Resource pack
`ElementalPack.zip` is your mythic weapon textures plus the cores and energy bubbles in ONE pack (a server can only send one). Each mythic weapon has its own model, so normal items stay vanilla.

## Retexturing the cores
Both cores can use custom textures from a resource pack. `ElementalCore-ResourcePack.zip` has a placeholder for each:
`assets/elementalpowers/textures/item/elemental_core.png` and `gold_core.png` (16x16 PNG; keep the file names).
1. Redraw the PNGs, re-zip so `pack.mcmeta` is at the top of the zip.
2. Host the zip with a direct link and set it as the server resource pack (host panel, or `resource-pack` and `resource-pack-sha1` in server.properties).
3. In `config.yml` set `core-item-model: "elementalpowers:elemental_core"` and `gold-core-item-model: "elementalpowers:gold_core"`, then restart.
Leave them empty until the pack is installed, or the cores show as a missing texture. New and given cores use the texture; old ones don't.

## Custom bubble textures
The energy bubbles can be your own art, one set per element. `ElementalCore-ResourcePack.zip` contains 3 placeholder PNGs per element in
`assets/elementalpowers/textures/font/bubbles/` (`<element>_full.png`, `_partial.png`, `_empty.png`). Replace them, keep the file names,
re-zip (with `pack.mcmeta` at the top), host the pack, then set `energy-bubble-style: custom` in `config.yml`. The default `text` style
works without any pack. (Players need the pack to see custom bubbles. Draw in full colour: the game does not tint them.)

## Mythic weapons (op-only: `/mythic list`, `/mythic give <weapon> [player] [replace]`)
- **Only one of each exists.** Every weapon that's handed out gets a serial number saved in `plugins/ElementalPowers/mythics.yml`. Any other copy
  (duplicates, old versions, creative copies) is deleted the moment it shows up in an inventory. `/mythic give <weapon> <player> replace`
  makes a new official copy and voids the old one. `/mythic list` shows who last held each.
- **Using them:** **Shift + right-click** with the weapon in your main hand. The weapon always wins over anything in your off hand
  (shield, food, blocks, totem). If something stops a use you're told why (cooldown left, not enough energy, nothing to aim at).
- **Cooldown:** 180 seconds per weapon (`mythic.cooldown-seconds`) on top of the energy cost. The Black Star Dagger only needs energy.
- **Damage:** netherite-equivalent: sword 8 (1.6/s), axe 10 (1.0/s), spear 5 (0.87/s). Dagger and Radiance hit lighter and faster (4.3 at 3.0/s,
  the same damage per second as a netherite sword). The mace keeps its normal stats.
- **Damage cap:** nothing the PLUGIN does (abilities, weapon effects) can hit for more than 6 hearts (`damage-cap-hearts`).
  Normal player damage (crits, sprint hits, arrows) is never capped.
- **Boost:** x1.5 (`mythic.boost`) when the wielder has a matching element.
- **Look:** each weapon has its own item model (`elementalpowers:<weapon>`), so only the real mythics use the custom textures.
  Each weapon also has particles: a glow at the hand while held, a trail on every swing and a burst on every hit
  (the dagger's glow is only visible to you, so it doesn't give you away while you're invisible).

| Weapon | Item | Boosted by | What it does |
|---|---|---|---|
| Zephyr | mace | Wind, Lightning | Every hit strikes the target with lightning bolts (3, or 5 boosted). Density III, Breach II and Wind Burst I. Free; short internal delay. |
| Solis | diamond spear | Fire | 7 energy: a fiery lunge, 7 hearts to everything you pass through, ignores shields. Also has Lunge III and ignores the lunge cooldown. |
| Worldroot | diamond axe | Acid, Earth | 7 energy: 10s of sword-speed swings, poison hits, +5 absorption hearts. |
| Tidal Blade | diamond sword | Water, Ice | 7 energy: for 10s your hits cause drowning (at most 6 hearts per target in total). Strength II while it's in your inventory in water or rain. Every hit chills (ice passive). |
| Black Star Dagger | iron sword | Dark | Invisible while in your inventory, wither hits. 4 energy, no cooldown: throw it and teleport up to 45 blocks (`mythic.dagger-range`). |
| Radiance | netherite sword | Light | 6 energy: pillar of sunlight where you aim (on an enemy it follows them). +2.5 hearts while sunny. |

Extra hearts from Worldroot, Gold's passive and Gilded Barrier are real absorption hearts (the plugin raises the max-absorption cap first;
plain `setAbsorptionAmount` does nothing on 1.21.2+).

## Halo awakening (ready for a future item)
A halo can be "awakened". For now only operators do it (`/halo awaken [player]`, `/halo unawaken [player]`). Awakened halos get a second
ring above the first. The future awakening item only needs to call `setAwakened(player, true)` in `ElementalPowers`, and any halo class can
read `ctx.awakened` for its own extra effect.

## Maces
Maces can't be crafted (`block-mace-crafting`). Zephyr is the only way to get one (`/mythic give zephyr`).

## Netherite
Netherite swords, axes, spears and all armor can't be made at a smithing table (`block-netherite-crafting`). Pickaxes, shovels and hoes still can.

## Lunge cooldown
20 seconds (`lunge-cooldown-seconds`). On Paper 26.3+ it uses the server's own lunge event (the lunge is simply cancelled while the cooldown runs).
Mythic weapons ignore it.

## Resource pack link
Put a direct download link in `resource-pack.url` in config.yml. On startup the plugin downloads it, checks it's a real zip (a "share" page
is the most common reason a pack doesn't apply), works out the SHA-1 itself, and logs what's wrong in the console. Players are sent the pack
when they join. Leave the `resource-pack` setting in server.properties/your host panel empty so the two don't fight.

## Troubleshooting
- `/ability info` shows your element, energy and why each ability is or isn't ready.
- `debug: true` in config.yml logs every ability attempt (including hotkey presses) to the console.

## Minecraft version
Built and checked against Paper 1.21.11 and Paper 26.3. A pack format of 97 means Minecraft 26.3: run Paper 26.3 on Java 25.
