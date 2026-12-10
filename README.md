# ElementalPowers (Paper 1.21.11)

Four elements, each with a passive, command-triggered abilities, themed particles, an always-on aura and a cooldown display.

## Build
Requires JDK 21 and Maven (`mvn package`), or push to GitHub and let the included workflow build it
(Actions tab -> latest run -> Artifacts). Put `ElementalPowers.jar` in your server's `plugins/` folder.

## How it works
- **Random element on join** (config: `random-element-on-join`).
- **Only operators can use `/element`:** `/element <fire|wind|water|earth|random|none> [player]`, `/element give [player] [amount]`.
- **Abilities (everyone):** `/a1`, `/a2`, `/a3` (or `/ability <n>`). Bind them to keys with any keybind/macro mod. `/ability` lists yours.
  Built-in hotkeys too: **F** = ability 1, **Shift+F** = ability 2.
- **Elemental Core:** right-click to reroll to a different element. Shaped recipe:
  Diamond Block / Netherite Ingot / Diamond Block, Heart of the Sea / Nether Star / Totem of Undying, Diamond Block / Netherite Ingot / Diamond Block.

## Elements (every ability has a 15 second cooldown)
| Element | Passive | Abilities |
|---|---|---|
| Fire | Fire resistance; 30% chance to ignite what you hit | 1 Explosion (5x5, 3.75 hearts, fire), 2 Flame Bolt |
| Wind | No fall damage | 1 Dash (keeps going until you hit something, sneak, or 2s pass), 2 Wind Palm, 3 Cyclone |
| Water | Dolphin's Grace | 1 Freeze (3 block radius, 4s), 2 Water Jet, 3 Tidal Wave |
| Earth | +2 hearts | 1 Photosynthesis (Resistance III + Regen III, 4s), 2 Grapple (no momentum), 3 Quake |

## Trust
- `/trust request <player>` asks someone to trust you (they get clickable [Accept] / [Deny] buttons, request lasts 60 seconds).
- `/trust accept <player>` accepts it. Trust is always mutual. `/trust deny <player>`, `/trust remove <player>`, `/trust list`.
- Trusted players are ignored by each other's abilities completely: no damage, knockback, fire, freezing, pulling, nothing,
  and beams and waves pass straight through them. The Fire passive's ignite chance skips them too.
- Saved in `plugins/ElementalPowers/trust.yml`, so it survives restarts.

## Element roll
When you join, get an Elemental Core reroll, or an op sets your element, the four element names flash on screen with matching
particles and ticking sounds, slowing down until they land on the result. The element only applies when it lands
(you can't use abilities while rolling). If you disconnect mid-roll you still get the element it was heading for.

## Details
- **Damage ignores armor, enchantments and the Resistance effect** (it uses the sonic-boom damage type), so an ability always does the
  same damage. Creative-mode players are still immune. Values are in half-hearts inside each ability in `Abilities.java`.
- **Freeze** locks a player completely for 4 seconds: no walking, jumping, camera turning, elytra, riptide, spear lunge, wind charges,
  fireworks, ender pearls, chorus fruit, placing blocks (webs) or item use. **The only thing a frozen player can do is eat.**
  Mobs are frozen and have their AI paused.
- **Cooldown display:** small bar per ability in your element's colour, on the action bar, shifted right toward the hunger bar
  (`cooldown-ui` and `cooldown-ui-offset` in config.yml).
- **Request limiter:** while an ability is on cooldown, its command / key press is dropped immediately (before Minecraft even runs it),
  and the display only sends a packet when something changes.
- **Particles:** you never see your own aura or ability particles; everyone else does.
- Cooldown length: `COOLDOWN_SECONDS` at the top of `Abilities.java`.
