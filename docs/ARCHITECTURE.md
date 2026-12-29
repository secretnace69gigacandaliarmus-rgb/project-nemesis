# Architecture

How Project Nemesis is built, and why. The short version for players is in the [README](../README.md).

## Rules

1. **He is a player.** `NemesisPlayer` extends `ServerPlayer` and joins through the player list, only without a computer
   behind it. Size, speed, health, hunger, reach, sounds, armor and damage are not copied, they are the real thing.
2. **He can only press keys.** The brain decides, but its decisions go through `Legs` (movement keys, mouse) and `Hands`
   (mouse buttons, hotbar). There is no way to move faster, hit farther or eat quicker than a player.
3. **He knows where his prey is, and nothing else for free.** He always knows the position of the player he hunts. Everything
   about how somebody fights he has to see for himself.
4. **Unknown is not zero.** A number he could not observe stays unknown (`Traits.UNKNOWN`), and the network gets told so.
5. **The world belongs to the server thread.** Learning runs in the background, on copies.
6. **Everything has a limit**: memory, search time, loaded land, thinking time.

## Overview

```mermaid
flowchart LR
    World[Minecraft world] -->|StateReader, Surveyor, MobLook| Brain
    subgraph Brain[NemesisBrain, 20 times per second]
        Perceive --> Judge --> Act
    end
    Act -->|fight| Combat[Combat: the network]
    Act -->|no fight| Hunter[Hunter: path search, food, portals]
    Combat --> Body[Legs and Hands]
    Hunter --> Body
    Body --> World
    World -->|what happened| Knowledge[(Knowledge)]
    Knowledge --> Dreamer[Dreamer: background thread]
    Dreamer -->|better region| Combat
```

## Packages

| Package | Content |
|---|---|
| `body` | the player without a computer: connection, keys, hands, inventory, his own chunks |
| `brain` | the decision cycle, fights, learning after a fight |
| `brain.net` | the neural network: layers, gradients, storage |
| `brain.fight` | what the network sees and can do, and a simulator with the combat rules of Minecraft |
| `brain.dream` | learning: practice fights, copies of players, the learning rule |
| `brain.memory` | what he knows about players and mobs, habits, experience, files |
| `brain.plan` | how to start a fight, character |
| `brain.sense` | reads the world for the brain |
| `hunt` | path search, walking, digging, building, travelling between dimensions |
| `rival` | who exists, dying and coming back, starter gear |
| `customization`, `client`, `networking` | editor, skins, brain page |
| `compat` | hints from other mods about their mobs |
| `commands`, `config`, `registry`, `events` | what the names say |

`brain.net`, `brain.fight` and `brain.dream` do not use a single Minecraft class. The same code runs in the game and in the
training that produced his instinct.

## The network

It is a real neural network, written for this mod in plain Java. No library, no internet, no graphics card.

```mermaid
flowchart LR
    S[234 senses] --> A[1024 neurons] --> B[1024 neurons]
    B --> P[256 neurons: region for one opponent] --> O[13 movements, 2 jump, 7 hands, 1 value]
    B --> M[256 neurons: region for another one] --> O2[same outputs]
```

- **Cortex** (`Cortex`): two layers with 1024 neurons each, shared by everything. It turns the situation into features.
- **Regions** (`Region`): 256 neurons and the outputs. Every opponent gets a region of his own, so learning about one
  player never damages what he knows about another player or a boss.
- **Instinct** (`Instinct`): the cortex and three regions (players, mobs, average human) ship with the mod, 2,095,173 values
  stored in 4 MB. Every mob adds 268,311 values, every player twice as many, because he also keeps a copy of that player.
- **Senses** (`Senses`): both fighters with health, armor, weapon, speed and recharge, the opponent as he was a reaction time
  ago, eight directions with walls, holes and water, the next projectile, other enemies, habits of the last seconds, and
  what he did last.
- **Decisions**: ten times per second he chooses a movement, whether to jump, and what the hands do (nothing, sword, axe,
  shield, draw, shoot, heal). Impossible options are removed before he chooses. One decision takes about 0.3 ms.

### How his instinct was trained

`tools/training` contains the program. It ran once for this version, outside of the game:

1. `Fight` simulates fights by the rules of 1.20.1: movement, recharge, critical hits, knockback, armor, shields and axes, bows,
   hunger, water, lava, cliffs. The unit tests compare it with the numbers of the game.
2. 640 fights run at the same time, against scripted humans of every skill (`Human`, `Style`), against older versions of himself,
   and against up to six invented mobs or bosses (`Bestiary`).
3. The learning rule is proximal policy optimization (`Policy.learn`, `Returns`): decisions that went better than expected
   become more likely. Rewards are damage dealt, damage taken, winning and losing. Wavering costs a little, so he moves like
   a person and does not twitch.

### How he learns in the game

After every fight with a player, and after important fights with mobs, `Dreamer` practices on one background thread with the
lowest priority:

1. **Watch.** During the fight he noted ten times per second what the player saw and did (`Records`, up to 4000 moments).
2. **Copy.** `Mirror` trains a copy of the player with these moments, starting from the average human. One sixth of the time is kept
   aside to check that the copy also predicts moments it has not seen.
3. **Compare.** A copy made from a few fights plays worse than the player it was made from, and a boss does things nobody can
   measure. Practicing against somebody weaker teaches the wrong things: in tests he got worse that way. So `Reality` compares how
   much damage he takes for the damage he deals, in the real fights (`Danger`) and in his imagination. If the real opponent is more
   dangerous, some of the practice fights are against a master (his own instinct with the equipment of the player), or the boss
   gets stronger, until both match.
4. **Practice.** `Dream` fights about 1500 times against this opponent, with the real equipment of both and his real reaction time,
   and improves only the region for him. For mobs and bosses the opponent is built from what he measured: health, speed, damage,
   reach, time between attacks, projectiles, area attacks. As long as he wins, a small pull back to what he did before
   (`Policy.stay`) keeps him from changing things that already work. He takes the average of the last while with him, not the last
   moment, because what he tries out goes up and down.
5. **Check.** The new region is only used if it is not worse than the old one. An undecided fight against a boss counts as lost,
   otherwise he learns to run away from it until the time is over.

He keeps practicing while he is dead, and now and then while he hunts, until he expects to win more than 85 % of the fights.

What he has learned decides **how** he fights. **How well** his body obeys is experience (`Skill`): from level 1 to 20 his reaction
time, his turning speed and the steadiness of his hand improve, and they end where a very good human ends.

## Fair reach

A client shows other players about three ticks late. A hit at exactly 3 blocks would therefore look like 3.5 blocks to the
player who gets hit. `Hands.mayHit` asks for all of this before every hit:

- at most 3 blocks from his eyes to the hitbox, right now
- at most 3 blocks from where the other player still **sees** him (`Watcher.seenDistance`)
- the target is in his crosshair, and no block is in between

Knockback, pauses between hits, sprinting and hunger follow the normal rules, because he is a normal player.

## Hunting

- `Rival.prey` always returns a living player: the one he was set on, otherwise the nearest. Distance does not matter.
- `OwnChunks` keeps the land around him loaded with its own tickets (3 chunks in every direction by default), because the
  distance a player loads would be far more than he needs.
- `PathFinder` is an A* search. All costs are ticks, so it compares a detour with digging, bridging or building a pillar. It works
  in slices of 1.3 ms per tick while he is already walking.
- `Patience` notices when he does not get any closer. Then he searches longer, then he also digs far away from his prey, and at last
  he gives up on this place and tries another one.
- `Navigator` walks the path: sprinting, jumping, leaping over gaps, climbing, doors, digging with the right tool. In deep water he
  swims with the sprint key like a player and comes up to breathe.
- `Traveler` follows into other dimensions. He uses the portal the player used, looks for one nearby, and if there is none for
  45 seconds he finds his own way.
- `Strategist` chooses how to begin: charge, ambush, snipe or stalk. It remembers how each of them went against this player.
- The network fights when nothing is in the way. If there is a wall, a hole or lava in between, the path search takes over.

## Memory

Every Nemesis has a folder `projectnemesis/<id>` in the world:

| File | Content |
|---|---|
| `knowledge.dat` | profiles of players and mobs, habits with confidence, experience, diary |
| `regions/*.bin` | what he has learned about each opponent |
| `mirrors/*.bin` | copies of players |
| `moments/*.bin` | what the copies are made from |

Files carry a version and a checksum and are replaced in one step, so a crash cannot leave half a file. A damaged file is renamed,
reported in the log and replaced by his instinct. A damaged entry in a list is skipped, the others stay. The limits are in the
settings (32 players, 48 kinds of mobs).

Who exists, who is dead and who hunts whom is in `data/projectnemesis_rivals.dat`. The template for new ones is in
`data/projectnemesis_starter.dat`.

## Mobs of other mods

He needs no list. `MobLook` takes what every living being has (health, armor, size, attack damage if there is one), decides by
several signs whether it is a boss, and leaves the rest unknown. `MobProfile` fills in what he measures while fighting: damage
before armor, reach, rhythm, speed, projectiles, area attacks. Other mods can add what they know:

```java
MobHints.register(new ResourceLocation("mymod", "ogre"), (ogre, traits) -> traits.areaRadius = 5);
```

## Threads

| Thread | Work |
|---|---|
| Server | everything that touches the world, including the network's decisions |
| `Nemesis dreams` | one thread per server, however many Nemesis there are: copying and practicing on copies of the data |
| IO pool of Minecraft | writing files |

The dream thread uses 80 % of one processor core by default and slows down to a quarter of that when a tick of the server takes
longer than 40 ms.

## Editor and network

Clients only draw and ask. `SaveRivalPacket` and `EditorActionPacket` are checked on the server every time (`GearMenu.mayEdit`:
creative mode or operator). His skin is put where the client keeps the skins of all players (`RivalSkins`), so he looks right
everywhere, also in the player list. Links to private networks are refused.

## Tests

| Level | Command | What |
|---|---|---|
| Unit tests | `./gradlew test` | network, simulator against the real numbers, learning rule, memory, damaged files |
| World tests | `./gradlew runGameTestServer` | body, hunting, building, fights, dying, saving on a running server |
| Proof | `./gradlew runGameTestServer -Pproof` | the same opponent before and after practicing |
| Hunts | `./gradlew runGameTestServer -Pwild=12` | players hidden in a normal world: on the surface, in closed rooms under the ground and the sea, on towers |
| Server | `tools/server-test.sh <jar>` | the finished jar on a real Forge server, with a restart |
| Client | `./gradlew runPhotoClient` | plays against him, measures his reach on the screen, clicks through the editor |

GitHub runs all of them for every push. Screenshots and the jar end up on the branch `test-results`.
