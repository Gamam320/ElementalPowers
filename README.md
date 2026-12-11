# ElementalPowers (Paper 1.21.11)

Eight elements, each with a passive, command-triggered abilities, a halo above your head and a small cooldown display.

## Build
Requires JDK 21 and Maven (`mvn package`), or push to GitHub and let the included workflow build it
(Actions tab -> latest run -> Artifacts). Put `ElementalPowers.jar` in your server's `plugins/` folder.

## How it works
- **Random element on join** (config: `random-element-on-join`), shown with a slot-machine style roll that slows down and lands on your element.
- **Only operators can use `/element` and `/halo`.**
  `/element <name|random|none> [player]`, `/element give [player] [amount]`, `/halo list`, `/halo <id|default> [player]`.
- **Abilities (everyone):** `/a1`, `/a2`, `/a3` (or `/ability <n>`). Bind them to keys with any keybind/macro mod. `/ability` lists yours.
  Built-in hotkeys too: **F** = ability 1, **Shift+F** = ability 2.
- **Elemental Core:** right-click to reroll to a different element. Shaped recipe:
  Diamond Block / Netherite Ingot / Diamond Block, Heart of the Sea / Nether Star / Totem of Undying, Diamond Block / Netherite Ingot / Diamond Block.
- **Trust:** `/trust request|accept|deny|remove|list`. Trusted players are ignored by each other's abilities completely.
- **`/abilities <element>`** (everyone): lists an element's passive and abilities.
- **Spear Lunge cooldown:** 20 seconds (`lunge-cooldown-seconds`). After a lunge the Lunge enchantment is taken off the spear and handed back when the time is up.

## Elements and abilities (cooldowns are all 15s for now; see "Cooldowns")
| Element | Passive | Abilities |
|---|---|---|
| Fire | Fire resistance; 15% chance to ignite what you hit | 1 Explosion, 2 Flame Bolt |
| Wind | No fall damage | 1 Dash (~33 blocks, hold S to stop), 2 Wind Palm (4.5 hearts), 3 Cyclone (3 hearts) |
| Water | Dolphin's Grace | 1 Water Jet, 2 Tidal Wave |
| Earth | +2 hearts | 1 Photosynthesis, 2 Grapple, 3 Quake (disables shields, hits through them) |
| Dark | Clarity: immune to blindness and darkness | 1 Void, 2 Life Steal |
| Light | Clarity: immune to blindness and darkness | 1 Flare, 2 Solar |
| Acid | Immune to all negative potion effects | 1 Acid Burst (Poison III), 2 Poison Cloud (Poison III) |
| Ice | Shift + right-click boots = Frost Walker II | 1 Freeze, 2 Ice Shards (loads 3, each left-click fires one) |

## Halos
Every player with an element has a halo floating above their head, always on unless they are invisible. It is visible to you and everyone
else, and it flares for about a second whenever you use an ability (and for the whole time Life Steal / Solar are active).
Each element has its own default halo; ops can swap with `/halo <id>`.

### Adding a new halo
1. Copy `FireHalo.java`, rename it, and change `id()`, `displayName()` and the particles in `render()`.
   `HaloContext` has helpers: `ring()`, `at()`, `spin()`, `radius()`, and `pulsing` (true while the halo should flare).
2. Register it in the `Halos` constructor: `register(new MyHalo());`
   (or `registerDefault(Element.X, new MyHalo())` to make it an element's default).
3. Pick it in game with `/halo <id>`.

## Cooldowns
All cooldowns live in `config.yml` under `cooldowns:` (seconds). `min-cooldown-seconds` (default 15) is a floor no ability can go under.
Lower it if you want some abilities faster than 15 seconds.

## Details
- **Damage ignores armor, enchantments (Protection etc.) and the Resistance effect.** Creative-mode players are still immune.
- **Freeze** locks a player for 4 seconds: no walking, jumping, camera turning, elytra, riptide, spear lunge, wind charges, fireworks,
  pearls, chorus fruit, placing blocks or item use. **The only thing a frozen player can do is eat.**
- **Cooldown display:** (1) the air-bubble row above your food bar fills up as your slowest cooldown recovers and vanishes when
  everything is ready (survival/adventure only; it steps aside underwater; `cooldown-bubbles`), and (2) a text line next to the
  hunger bar: `1 Explosion ✔   2 Flame Bolt 9` (name + tick = ready, number = seconds left; `cooldown-ui`, `cooldown-ui-offset`).
- **Request limiter:** pressing an ability that is on cooldown is dropped immediately.
- **Particles:** you don't see your own ability particles (set `show-own-ability-particles: true` to see them); everyone else does.

## Retexturing the Elemental Core
The core is an echo shard carrying a custom tag. To give it your own look:
1. Use the included `ElementalCore-ResourcePack.zip` (or edit it). Its texture is
   `assets/elementalpowers/textures/item/elemental_core.png` (a 16x16 PNG with transparency; 32x32 etc. also works).
   Redraw that file in any pixel editor (Piskel, Aseprite, GIMP...) and keep the same name.
2. Re-zip so `pack.mcmeta` is at the top of the zip (not inside an extra folder).
3. Host the zip somewhere with a direct download link and set it as your server's resource pack
   (host panel "resource pack" box, or `resource-pack=` and `resource-pack-sha1=` in server.properties).
4. In the plugin's `config.yml` set `core-item-model: "elementalpowers:elemental_core"` and restart.
   Cores crafted or given afterwards use the texture (old ones keep the echo shard look).
Until the pack is installed, leave `core-item-model` empty or the core will show as a purple-and-black missing texture.
