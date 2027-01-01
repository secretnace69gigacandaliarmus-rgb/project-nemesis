# Architecture

How Project Nemesis is built, and why. The short version for players is in the [README](../README.md).

## Rules

1. **He is a player.** `NemesisPlayer` extends `ServerPlayer` and joins through the player list, only without a computer
   behind it. Size, speed, health, hunger, reach, sounds, armor and damage are not copied, they are the real thing. Only if somebody
   wants it he gets another body (`Physique`), and everybody can see that.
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
    Orders[Squads: teams, orders, games] --> Mission
    subgraph Brain[NemesisBrain, 20 times per second]
        Mission --> Perceive --> Judge --> Act
    end
    Act -->|fight| Combat[Combat: the network]
    Act -->|no fight| Hunter[Hunter: path search, posts, food, portals]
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
| `rival` | who exists, dying and coming back, starter gear, what is special about his body |
| `squad` | teams, orders, treasures, games, drawn paths, and what an order means at this moment |
| `kit` | starter kits, saved on the computer and not in the world |
| `director`, `client.director` | director mode: who is in it, what he sees, and the menu around the world |
| `customization`, `client`, `networking` | editor, commander, skins, brain page |
| `compat` | guns of another mod, hints from other mods about their mobs |
| `commands`, `config`, `registry`, `events` | what the names say |

`brain.net`, `brain.fight` and `brain.dream` do not use a single Minecraft class. The same code runs in the game and in the
training that produced his instinct.

## The network

It is a real neural network, written for this mod in plain Java. No library, no internet, no graphics card.

```mermaid
flowchart LR
    S[291 senses] --> A[1536 neurons] --> B[1536 neurons]
    B --> P[512 neurons: region for one opponent] --> O[14 movements, 2 jump, 9 hands, 1 value]
    B --> M[512 neurons: region for another one] --> O2[same outputs]
```

- **Cortex** (`Cortex`): two layers with 1536 neurons each, shared by everything. It turns the situation into features.
- **Regions** (`Region`): 512 neurons and the outputs. Every opponent gets a region of his own, so learning about one
  player never damages what he knows about another player or a boss. Fights with guns have separate regions, because they
  have little in common with swords. All other Nemesis share one.
- **Instinct** (`Instinct`): the cortex and four regions (players, guns, mobs, average human) ship with the mod, 6,010,472
  values stored in 12 MB. Every mob adds 800,282 values, every player twice as many, because he also keeps a copy of that player.
- **Senses** (`Senses`): both fighters with health, armor, weapon, speed and recharge, both guns with bullets, sights and scatter,
  the opponent as he was a reaction time ago, eight directions with walls, holes and water, the next place to hide, the next
  projectile, friends and other enemies, habits of the last seconds, and what he did last.
- **Decisions**: ten times per second he chooses a movement (also towards cover), whether to jump, and what the hands do (nothing,
  sword, axe, shield, draw or aim, shoot, heal, shoot from the hip, reload). Impossible options are removed before he chooses.
  One decision takes about 0.3 ms.

### How his instinct was trained

`tools/training` contains the program. It ran once for this version, outside of the game:

1. `Fight` simulates fights by the rules of 1.20.1: movement, recharge, critical hits, knockback, armor, shields and axes, bows,
   hunger, water, lava, cliffs. The unit tests compare it with the numbers of the game.
2. About 750 fights run at the same time: duels against scripted humans of every skill (`Human`, `Style`) and against older versions
   of himself, with and without guns, teams of up to four against each other, everybody against everybody, and one to four of them
   against up to six invented mobs or bosses (`Bestiary`). In teams all of them learn at once.
3. The learning rule is proximal policy optimization (`Policy.learn`, `Returns`): decisions that went better than expected
   become more likely. Rewards are damage dealt, damage taken, winning and losing, in a team also a part of what the others do.
   Wavering costs a little, so he moves like a person and does not twitch.

The brain of version 1.0 was the seed: the larger network began as an exact copy of what the smaller one did, with room to grow.

**The shield rule.** Two networks that fight each other find out that nobody can hurt somebody who never lowers his shield, and then
nothing happens anymore. So his arm gets tired (`ShieldArm`): after 30 ticks without a blow the shield has to come down for a moment. In
the game this only counts when two Nemesis fight each other. Against humans and monsters he may hold his shield as long as they like.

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
   reach, time between attacks, projectiles, area attacks. What nobody can measure differs from fight to fight, so he learns
   something that works either way: how long it rests after a blow, whether a shield dazes it, whether it throws whoever holds the
   shield (`Mob.unpredictable`). As long as he wins, a small pull back to what he did before (`Policy.stay`) keeps him from changing
   things that already work. He takes the average of the last while with him, not the last moment, because what he tries out goes up
   and down.
5. **Check.** The new region is only used if his chance has clearly risen, by at least 3 %. An imagined opponent is never exactly
   like the real one, and 28 comparisons with real fights showed that a practice without a clear result makes him worse. An undecided
   fight against a boss counts as lost, otherwise he learns to run away from it until the time is over.

He keeps practicing while he is dead, and now and then while he hunts, until he expects to win more than 85 % of the fights.

**Hopeless opponents.** Whoever loses every fight learns nothing, except to run away. If he wins less than a quarter of the first 160
imagined fights against a monster, it starts again with a third of its strength and gets stronger as soon as he wins most of the fights
(`Dream.stepByStep`). In the last part it is as strong as the real one, and only these fights count for his chance to win. In the
beginning he is also drawn to his shield, more than he would choose by himself, and this fades away: who has never raised it at the
right moment does not find out what it is good for.

**Reality first.** What goes into his brain in the game has to look like what went in while he practiced. A comparison of all 291 senses
in both worlds showed what was missing: the roar of a ravager was mistaken for a very long bite, monsters that do not move an arm
seemed to do nothing, and an imagined monster could stand inside of him.

After fights with other Nemesis he practices against himself, at most every ten minutes. One of them cannot learn from recorded
moments of another one, because they already know how they think.

What he has learned decides **how** he fights. **How well** his body obeys is experience (`Skill`): from level 1 to 20 his reaction
time, his turning speed and the steadiness of his hand improve, and they end where a very good human ends.

### What is not learned

The network knows nothing about potions, pearls and totems. `Tricks` uses them by fixed rules, the same ones every player knows: drink
what makes you stronger before somebody is close, throw what harms while you run at him, a pearl for somebody on a tower or somebody who
runs away, a totem into the hand when the next blows could be the last ones. What a potion does is read from the potion, so those of
other mods work as well, and for the undead harm and healing are the other way around. The throw is calculated: the speed of both, the
time until it gets there, and whether something is in the way. While he is busy with it the network has a break.

## Fair reach

A client shows other players about three ticks late. A hit at exactly 3 blocks would therefore look like 3.5 blocks to the
player who gets hit. `Hands.mayHit` asks for all of this before every hit:

- at most 3 blocks from his eyes to the hitbox, right now
- at most 3 blocks from where the other player still **sees** him (`Watcher.seenDistance`)
- the target is in his crosshair, and no block is in between

Knockback, pauses between hits, sprinting and hunger follow the normal rules, because he is a normal player. Only a giant reaches
further, by three blocks for every time he is larger than a player.

## Teams, orders and games

- `Squads` knows the teams and all orders. What counts for one of them is, in this order: the game that is running, his own order,
  the order of his team, the order for everybody. A game never changes the orders below it, so nothing has to be restored afterwards.
- `Mission` translates an order into what matters at this moment, four times per second: somebody to go after, a place to be
  (`Post`), and who is a friend or an enemy. How he gets there and how he fights is decided elsewhere.
- **Friends** are members of the same team, everybody without a team as long as nobody told them to fight each other, and whoever
  has the same target of an attack. A bodyguard has no friends among those who go after the one he guards. `NemesisPlayer.isAlliedTo`
  answers for the whole game, so swords, arrows and bullets spare them. Every team is also a team on the scoreboard, for the colors and
  for other mods.
- **One target for all**: `Focus` spreads them over several enemies and lets them deal with one strong enemy together. The senses
  tell the network where friends are, whom they fight, and whether one of them stands in the line of fire.
- `Captain` makes the plan of a team when it is about treasures: who defends, attacks, carries, escorts the carrier, cuts off a thief,
  gets the own treasure back or picks up one that lies around. It counts who is alive on both sides, so a team that is ahead attacks with
  more of them, and sends attackers from the side and together. `Mission` carries the part of each of them out.
- `Route` is a path somebody has drawn. It comes before every order and every game. On the way he only fights whoever attacks him or stands
  in front of him.
- `Treasures` keeps the block and its content while it is carried around. Every way to lose it (death, logging out, explosions, pistons,
  the end of the session) ends with the block at its place.
- `Match` is a game: countdown, points, clock, waves of monsters (`Waves`), ranking. In a boss fight it also says who belongs together,
  whatever the teams are, and lends the boss another body, which is never saved.
- **Off** (`Squads.wake`) stops the brain before it thinks. The body stays in the game and is invulnerable, because it could not
  defend itself.

Whoever strolls, waits or guards breaks nothing on his way. The path search then treats every wall as if it could not be broken
(`Navigator.walkTo`), and builds only if there is no other way. From a roof without stairs he jumps, up to eight blocks if he is healthy.

### Survival

`Survivor` decides whether to stand and fight or where to run, without knowing any danger by name:

- Monsters are compared with himself and his friends nearby: health, armor and damage of both sides.
- Where something has hurt him that is no creature, he stays away for a while.
- Things that move and are neither alive nor from vanilla (a tornado, a wave, a machine) count as dangerous on the line on which
  they are moving, half a minute ahead. High ground helps.
- Large things of other mods are often only a point in the world, without a solid body. Such a thing counts as huge: it does harm far
  around it and on a wide lane.
- Rising water and spreading lava count more the closer and the higher they are.

He rates 48 places around him, together with the way there, and runs to the best one. If there is none and somebody is right behind him,
he turns around and fights.

If something huge is too fast for him to leave its lane in time, or if things fall from the sky, he hides in the ground (`Shelter`): twelve
blocks down, eighteen if it makes craters, a block above his head, and up again when nothing dangerous is left. If something reaches him in
there, he digs deeper, and while he waits he eats and heals himself. A hole that turns out to be a bad idea, because water or fire comes
in, is given up at once.

Running only helps against somebody who is slower. So he remembers how fast each kind of monster has come at him, and stands his ground
against those who are as fast as he is, unless they are far too many. If the first of them is well ahead of the others, he turns around
and fights that one.

## Director mode

- `Directors` knows who is in it. He becomes a spectator. What he was before, game mode and place, is written into his own player data, so he
  gets it back even if the game crashes in between.
- Five times per second he gets a `DirectorStatePacket`: for everybody a `Sighting` (place, health, what he does, where he is going, his
  planned way, his drawn path) and all treasures and bases. Teams, orders, kits and everything else come with the same `Overview` that
  the commander uses.
- **Their point of view** is the spectator camera of Minecraft, plus what the game leaves out: his hand is drawn by the game's own
  renderer (`HisView`), and a `WatchPacket` every tick tells hotbar, health, hunger, air, his target and the keys he presses.
- **The menu around the world** (`DirectorScreen`) does not draw anything into the world. `WorldView` remembers how the world was drawn in this
  frame and projects places onto the screen, and back again for the mouse. So lines, names and boxes are never hidden by a wall, and no
  shader mod can disturb them.
- Everything he does goes through `DirectorPacket` or `CommandPacket` and is checked on the server.

`Physique` changes his body: health, size, speed and strength are ordinary attributes and the ordinary size of an entity, so
hitboxes, the path of an arrow and other mods all see the same. Clients learn his size with his skin.

## Guns

`Firearms` is the only thing the rest of the mod knows about guns, and without a gun mod it is empty. `TaczFirearms` fills it for Timeless
and Classics Zero:

- `Gun` holds the numbers that decide a fight (damage by distance, armor, scatter, rate, magazine, recoil and so on), read from the gun
  mod together with all attachments. So he can judge guns of any gun pack, also in his practice fights.
- He pulls the trigger through the functions the server calls when the message of a real player arrives. Magazine, cooldown, spread
  and scripts of gun packs work as usual. What the game of a real player does by itself, for example working the bolt, `Hands` does for him.
- `Aim.gun` leads the target, holds against the recoil and fires as soon as the bullet would probably hit, but never through a friend.
- If another version of the gun mod behaves differently, he goes without guns and the log says why. The world goes on.

## Hunting

- Distance does not matter. Without a certain target he goes after the nearest player who can be hurt.
- `OwnChunks` keeps the land around him loaded with its own tickets (3 chunks in every direction by default), because the
  distance a player loads would be far more than he needs.
- `PathFinder` is an A* search. All costs are ticks, so it compares a detour with digging, bridging or building a pillar. It works
  in small slices while he is already walking. All of them together get 5 ms per tick (`SearchTime`), so many of them search longer instead
  of slowing down the server.
- `Patience` notices when he does not get any closer. Then he searches longer, then he also digs far away from his prey, and at last
  he gives up on this place and tries another one.
- `Terrain` knows how high every block really is, in sixteenths: slabs, carpets, snow, stairs, paths, beds. Whether he can jump somewhere,
  whether his head fits below a ceiling and where his feet are depends on that. Whoever builds or digs through a slab or a carpet
  has to take it away first. Cobwebs and powder snow count as walls. Trapdoors are opened by hand.
- `Navigator` walks the path: sprinting, jumping, leaping over gaps, climbing, doors, digging with the right tool. In deep water he
  swims with the sprint key like a player and comes up to breathe.
- Beside a ladder, an open door or an open trapdoor there are only two tenths of a block more room than a player needs, so there he aims
  for the middle of what is left. An open trapdoor right above a ladder is climbed through, like in the game.
- He counts how long he has been at the same place, and not how old his plan is: whoever hunts somebody who runs around makes a new plan
  twice per second, and every one of them looks fresh. What did not work twice he avoids for 40 seconds, unless there is no other way.
- `Chase` knows the oldest trick of all: somebody runs around a tree, and both are equally fast. It looks at the last six seconds, and if that
  was a circle around something he waits for the other one, or turns back and meets him on the other side. Dancing around each other in an
  open field is an ordinary fight, that is a matter for the network.
- If two of them want to go through the same door and push each other against its frame, one of them takes a step back.
- `Hunter.watch` is the last resort: whoever wants to get somewhere but has not moved for eight seconds takes a few steps to the side, after
  twenty seconds also a bodyguard may dig, and after 35 seconds he is put on the next free spot.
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

Who exists, who is dead, all teams, orders, paths, bodies and treasures are in `data/projectnemesis_rivals.dat`. Starter kits are in
`config/projectnemesis/kits`, one file each. The template for new ones is in
`data/projectnemesis_starter.dat`.

Version 1.0 wrote version 1 of these files. Profiles, habits and recorded moments are taken over. What he had practiced does not fit into
the larger network, so it is dropped and practiced again.

If something goes wrong in his head, for example because of something strange in another mod, the error is written to the log and he
starts again with a clear mind. If it happens again and again he is switched off, and the world goes on.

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

## Editor, commander and network

Clients only draw and ask. `SaveRivalPacket` and `EditorActionPacket` are checked on the server every time (`GearMenu.mayEdit`:
creative mode or operator), and so is every click in the commander (`CommandPacket`, `CommanderItem.mayCommand`). Its screen shows what
`Overview` writes twice per second while it is open. His skin is put where the client keeps the skins of all players (`RivalSkins`), so he looks right
everywhere, also in the player list. Links to private networks are refused.

## Tests

| Level | Command | What |
|---|---|---|
| Unit tests | `./gradlew test` | network, simulator against the real numbers, learning rule, memory, damaged files |
| World tests | `./gradlew runGameTestServer` | body, hunting, building, fights, dying, saving, teams, treasures and games on a running server |
| Proof | `./gradlew runGameTestServer -Pproof` | the same opponent before and after practicing |
| Hunts | `./gradlew runGameTestServer -Pwild=12` | players hidden in a normal world: on the surface, in closed rooms under the ground and the sea, on towers |
| Server | `tools/server-test.sh <jar>` | the finished jar on a real Forge server, with a restart |
| Guns | `tools/gun-test.sh <jars>` | the finished jar with the real gun mod on a real Forge server: every gun, targets, team battles, a horde |
| Client | `./gradlew runPhotoClient` | plays against him, measures his reach on the screen, clicks through the editor and the commander |
| Measuring | `./gradlew runGameTestServer -Pmeasure` | not a test: repeats fights between equals, fleeing and a crowd, and writes down how long everything takes |
| Floors | `./gradlew runGameTestServer -Psuite=floors` | hunting, following, fighting, climbing and digging on 36 kinds of floors, and in houses with stairs, ladders and trapdoors. Everything that leaves room for luck runs several times |
| Treasure games | `./gradlew runGameTestServer -Psuite=war` | not a test: 18 games with 1 to 5 on each side, who did what, how long somebody was stuck |

GitHub runs all of them for every push, except the measuring and the treasure games. Screenshots and the jar end up on the branch `test-results`.
