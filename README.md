# ElementalPowers (Paper 1.21.11)

Four elements, each with a passive, command-triggered abilities, themed particles and an always-on aura.

## Build
Requires JDK 21 and Maven.

    mvn package

The jar appears at `target/ElementalPowers.jar`. Drop it in your Paper server's `plugins/` folder.

## How it works
- **Random element on join:** anyone with no element gets one at random (config: `random-element-on-join`).
- **Only operators can use `/element`:**
  - `/element <fire|wind|water|earth|random|none> [player]`
  - `/element give [player] [amount]` gives Elemental Cores
- **Abilities (everyone):** `/a1`, `/a2`, `/a3` (or `/ability <n>`). They only talk on the action bar, so they're ideal to bind
  to keys with any keybind/macro mod that can run a command. `/ability` alone lists your abilities.
  Built-in hotkeys too: **F** = ability 1, **Shift+F** = ability 2 (config: `hotkeys`).
- **Elemental Core:** right-click it to reroll to a *different* random element. Craft it (shaped):

      Diamond Block   Netherite Ingot   Diamond Block
      Heart of Sea    Nether Star       Totem of Undying
      Diamond Block   Netherite Ingot   Diamond Block

  Edit `ElementCore.registerRecipe()` to change the cost.
- **Aura:** always shown on anyone with an element, unless they're invisible (potion or vanish) or in spectator.

## Elements
| Element | Passive | Abilities |
|---|---|---|
| Fire | Fire resistance; 30% chance to ignite what you hit | 1 Explosion (5x5, 3.75 hearts, fire), 2 Flame Bolt |
| Wind | No fall damage | 1 Dash (~8 blocks), 2 Wind Palm (3 block radius, big knockback, 3.5 hearts), 3 Cyclone |
| Water | Dolphin's Grace | 1 Freeze (3 block radius, 4s), 2 Water Jet, 3 Tidal Wave |
| Earth | +2 hearts | 1 Photosynthesis (Resistance III + Regen III, 4s), 2 Grapple, 3 Quake |

Damage numbers are in half-hearts (2.0 = 1 heart) inside each ability method in `Abilities.java`.
Cooldowns are the second argument of each `new Ability(...)` in the `Abilities` constructor.
Particle colours are the `Color` constants at the top of `Abilities.java`.
