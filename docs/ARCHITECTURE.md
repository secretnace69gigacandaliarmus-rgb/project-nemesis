# Architecture

This document describes the whole mod across all ten phases. What already exists is marked **done**, everything else is
the plan the next phases follow. [CHECKLIST.md](CHECKLIST.md) tracks the progress.

## Rules that every phase keeps

1. **Body and brain are separate.** `NemesisEntity` can move, look, hit and wear things. It never decides. The brain
   decides, but can only ask the body for actions the rules of the game allow.
2. **He only knows what he perceived.** The brain never reads the world directly. It works on observations with a time,
   a source (seen, heard, felt, remembered) and a confidence.
3. **Unknown is not zero.** A value that could not be observed stays unknown, for players as well as for mobs of other mods.
4. **Everything has a limit:** memory, search areas, path lengths, thinking time.
5. **The server decides.** Clients only draw and send requests, and the server checks every request again.
6. **No neural network.** Learning uses small, readable statistics. They need few fights, cost almost nothing and can be
   shown and explained in game.

## Overview

```mermaid
flowchart LR
    World[Forge events and senses] --> Perception
    subgraph Brain
        Perception --> Analysis[Player, enemy and boss analysis]
        Analysis --> Threat[Threat assessment]
        Threat --> Strategy[Strategic planner]
        Strategy --> Decision[State machine and utility scoring]
        Decision --> Tactic
    end
    Tactic --> Body[NemesisEntity]
    Body --> Outcome[Outcome of the action]
    Outcome --> Rewards --> Learning
    Learning --> Memory[(Memory)]
    Memory --> Analysis
    Memory --> Decision
```

## Packages

| Package | Content | Phase |
|---|---|---|
| `com.projectnemesis` | entry point | 1, done |
| `registry` | entity, items, sounds, menu, creative tab | 1, done |
| `entity`, `entity.ai` | body, attack timing, chase goal | 1, done |
| `client`, `client.screen` | model, poses, glow, skins, editor | 1, done |
| `customization` | name, skin, starter gear, tool | 1, done |
| `networking` | editor messages | 1, done |
| `events` | game start | 1, done |
| `brain`, `brain.perception`, `brain.decision`, `brain.tactical`, `brain.strategic` | decision cycle | 2 |
| `learning.adaptation` | player profiles | 3 |
| `learning`, `learning.rewards` | rewards, tactic statistics | 4 |
| `memory`, `memory.storage` | three memory layers, saving, migration | 5 |
| `analysis`, `analysis.entities`, `analysis.bosses`, `compatibility` | unknown mobs and bosses | 6 |
| `hunting` | search and pursuit | 7 |
| `evolution`, `equipment` | progression, gear comparison, personality | 8 |
| `commands`, `config` | `/nemesis`, settings, performance | 9 |

`customization` is not in the original list. It was added on request in phase 1.

## The body (done)

What the brain will be able to use:

| Method | Rule it enforces |
|---|---|
| `tryMeleeAttack(target)` | weapon ready, target in reach, clear line of sight. Returns whether it hurt. |
| `isWithinMeleeAttackRange(target)` | 2.2 blocks from his eyes to the hitbox. A player reaches 3. Works for huge bosses. |
| `getAttackInterval()` | derived from the attack speed attribute, so every weapon has its own pace, also from other mods |
| `getNavigation()`, `PURSUIT_SPEED` | 5.1 blocks per second. Walking players are caught, sprinting players (5.6) get away. |
| `getBag()`, `setGear(slot, stack)` | carried and worn items, all dropped on death |

In phase 1 vanilla goals drive the body. `NemesisMeleeGoal` already follows rule 2: out of sight, he walks to the spot
where he last saw the target and gives up if nobody is there. Phase 2 replaces the goals with one goal that carries out
the plan of the brain.

`LivingEntity` already has a `getBrain()` from Minecraft. The brain of this mod is reached through `nemesisBrain()`, so the
two are never confused.

### Name, skin and starter gear (done)

```mermaid
sequenceDiagram
    participant P as Player (client)
    participant S as Server
    P->>S: right-click with the Nemesis Tool
    S->>P: OpenEditorPacket (only in creative mode or as operator)
    Note over P: preview on this client only
    P->>S: SaveAppearancePacket
    S->>S: check rights and distance, repair the values
    S-->>P: name and skin reach everyone as entity data
    P->>S: EditorActionPacket (gear, or use for new ones)
```

- `Appearance` holds name, color and skin. Its constructor repairs any input, so no other class has to check it again.
- `SkinSource` turns what was typed into a player name, link, embedded picture or file name.
- `SkinLoader` downloads in the background on the client. It refuses addresses in the local network, because the skin was
  chosen by someone else.
- `StarterTemplate` is saved with the world and applied to every new Nemesis.

## Decision cycle (phase 2)

PERCEIVE → ANALYZE → EVALUATE → PLAN → ACT → OBSERVE RESULT → REWARD → LEARN → UPDATE MEMORY

| Rhythm | Default | Work |
|---|---|---|
| Reflex | every tick | carry out the current tactic, attack timing |
| Tactical | every 5 ticks | snapshot, threat, choose or keep a tactic |
| Strategic | every 40 ticks | goal: hunt, fight, recover, prepare |

Each Nemesis thinks at a different tick. Far from all players the intervals grow. Everything runs on the server thread:
one tactical cycle works on numbers that were collected before and does not search the world.

**State machine.** It fixes which tactics are possible at all.

| State | Enter | Leave |
|---|---|---|
| Idle | no target, no trail | something was perceived |
| Searching | trail without sight | target seen, trail cold |
| Engaging | target seen | sight lost, risk too high, target dead |
| Retreating | risk above his tolerance | recovered, cornered |
| Recovering | safe and weakened | healthy again, attacked |

**Utility scoring.** Among the possible tactics the highest score wins:

```
score = fit to the situation + personality + learned value + curiosity - risk - predictability
```

A chosen tactic keeps a small bonus, so he does not switch back and forth. Behavior trees are used inside tactics with
several steps, such as a fake retreat.

**Tactics** implement one interface: precondition, fit, start, tick, success, failure, cooldown, reward.

## Learning (phases 3 and 4)

**Player profile.** For every habit (shield, bow, jump attacks, retreats, healing and so on) he counts how often it was
possible and how often it happened. Older observations slowly fade, because players change. The counts give a rate and a
confidence:

| Level | Meaning |
|---|---|
| Unknown | fewer than 5 observations |
| Weak assumption | the rate could still be chance |
| Likely | clearly more often than usual |
| Confirmed | at least 20 observations and a narrow margin |

Predictions are recorded and compared with what really happened. Wrong ones lower the confidence.

**Tactic values.** A contextual bandit stores one average reward per tactic and situation. A situation is a coarse mix of
distance, own health, number of enemies and the style of the opponent, about 90 in total. With few attempts in a
situation, the value leans on the average of the tactic over all situations:

```
value = (attempts * average here + 4 * average everywhere) / (attempts + 4)
curiosity = c * sqrt(ln(all attempts) / (attempts + 1))
```

The curiosity term makes him test tactics he hardly knows. How strong it is depends on his personality. Rewards of a
tactic are collected while it runs and counted once at the end, limited to a fixed range, so one lucky hit cannot spoil
everything. All weights come from the config.

## Memory (phase 5)

| Layer | Content | Place | Lifetime |
|---|---|---|---|
| Short | current fight, last attacks | RAM | minutes |
| Medium | current hunt, last encounters | entity data | days |
| Long | player profiles, tactic values, boss profiles | world data, one record per Nemesis | unlimited, but bounded in size |

- A Nemesis has an ID of his own that is independent of the entity. His record survives his death.
- Profiles are stored per player UUID and never mixed.
- Entries carry time, importance and confidence. When the space is used up, the least valuable entry goes.
- Every record has a `DataVersion`. Older versions are migrated step by step. Each entry is read on its own, so a damaged
  one is skipped and logged.

Phase 1 already saves this way: one compound per entity, a version number, damaged entries become defaults (tested).

## Unknown mobs and bosses (phase 6)

`EntityAnalysisSystem` builds a profile per entity type from public attributes, equipment, effects and above all from what
happens: damage, distance and time of every hit, movement, immunity, summons. Every value is optional. A missing attribute
means unknown, never zero, and is replaced by observation. Bosses are recognized by several signals together (health,
damage, size, boss bar, area damage, summons), not by name. Attack cycles come from the intervals between observed attacks.
`ModCompatibilityRegistry` lets other mods add details, but nothing depends on it.

## Hunting (phase 7)

He keeps an assumed position with an uncertainty that grows over time. He searches the most likely places first, along the
last known direction and known escape routes. New clues shrink the uncertainty.

An entity in an unloaded chunk does not tick, and forcing chunks to stay loaded is out of the question. The working
alternative: his record continues the hunt as numbers, at walking speed along the assumed route. When this route reaches an
area that is loaded anyway, he returns to the world there, out of sight. Dimension changes use portals and can be switched off.

This is also where he appears in survival worlds by himself for the first time.

## Evolution, gear and personality (phase 8)

Experience buys small steps on four paths (attack, defense, tactics, gear) with a fixed end each. The recovery after a swing,
for example, can improve from 1.6 to 1.1 times that of a player, never below 1. Gear comes from the ground, from defeated
enemies and from crafting with materials he collected. `EquipmentEvaluator` compares by effect. Personality shifts the
weights of the utility scoring and nothing else, so every archetype uses the same code.

## Several Nemesis and several players (phases 7 to 9)

Every Nemesis has his own brain and memory. In sight of each other they share facts such as positions or a confirmed
weakness, not decisions. Phase 9 adds `/nemesis`, all settings, a limit for active ones and a measured time budget.

## Tests

| Level | Where | Proves |
|---|---|---|
| Unit | `src/test` | calculations and parsing, without Minecraft |
| World | `src/gametest` | behavior on a running server, `./gradlew runGameTestServer` |
| Finished jar | `tools/server-test.sh` | a real Forge server starts, saves and restarts with it |
| Real client | `PhotoClient` | editor and look, with screenshots, `./gradlew runPhotoClient` |

GitHub runs all four for every push and puts the jar and the screenshots on the branch `test-results`.

## Limits worth knowing

- He finds paths with Minecraft's navigation. He does not climb ladders, build or dig yet.
- Forge fires no event for "a player dodged". Such habits have to be concluded from movement and are less certain.
- A client can only be trusted as far as the server sees it. Reaction times therefore include the player's connection.
