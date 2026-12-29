# Project Nemesis

A second player joins your world, and he is only there for you. He always knows where you are, he plays by the same rules as
you, and after every fight he is harder to beat.

For Minecraft **1.20.1** with **Forge 47**. No other mod, no account and no internet connection is needed.

![Nemesis next to a player](docs/nemesis.png)

## What he does

- **He is a player.** Same size, same speed, 20 health, hunger, the sounds of a player, a name in the player list. No extra
  reach, no extra damage.
- **He finds you everywhere.** He knows where you are at any distance and in any dimension, and he keeps his own land loaded. Walls
  get dug through, ravines get bridged, towers get climbed.
- **He learns.** He watches how you fight, builds a copy of you in his head and fights about 1500 times against it. The same goes for
  every mob and every boss he meets, also from other mods.
- **He comes back.** If you kill him, he thinks about it for a minute or more and joins again.
- **He brings the same gear as you**, so the fight is even. If he remembers that you hide behind a shield, he brings an axe. You can
  also choose his gear yourself.

## Install

Put `projectnemesis-forge-1.20.1-1.0.0.jar` into the `mods` folder. On a server, the server and every player need it.

## Call him

| Way | How |
|---|---|
| Survival | Craft the **Challenge for Nemesis** (paper, red dye, ender pearl, iron sword, in any order) and right-click the ground |
| Creative | Take it from the creative tab **Project Nemesis** |
| Command | `/nemesis summon` |
| By himself | Set `appearsByHimself = true` in the settings, then he joins after an hour of play |

If he is dead or was sent away, this brings the same one back, with everything he has learned.

## Make him yours

Right-click him with the **Nemesis Tool** (creative tab), or click into the air if he is not near you. This needs creative mode or
operator rights.

- **Name** and its color, with or without a name above his head.
- **Skin**: a player name, a link to a picture, HTML code with `<img src="...">`, an embedded picture, or `file:name.png` from the
  folder `nemesisskins`.
- **Character**: Predator sneaks up on you, Strategist waits until you are busy, Berserker just attacks, Hunter shoots, and three more.
- **Gear**: his whole inventory. What you put in becomes his starter gear. It vanishes when he dies, so he is no source of free diamonds.
- **Brain**: what he is doing, what he knows about you, how his chance to win has changed, and buttons to send him away or erase him.
- **Use for new ones**: every new Nemesis of this world starts like this one.

Right-click a mob or a boss with the tool and he goes after it.

## Commands

Operators only. Without a name, the first Nemesis is meant.

| Command | Shows or does |
|---|---|
| `/nemesis status` | where he is, whom he hunts |
| `/nemesis brain` | size of the network, fights, current practice |
| `/nemesis memory` | everybody he has fought, and his diary |
| `/nemesis profile` | what he knows about the habits of each player, and how sure he is |
| `/nemesis tactics` | his plan, and what has worked against whom |
| `/nemesis evolution` | level, reaction time, deaths |
| `/nemesis hunt <target>` | sets him on a player, a mob or a boss |
| `/nemesis dream` | practice now against everybody he knows |
| `/nemesis summon`, `dismiss`, `forget` | call him, send him away, erase him |
| `/nemesis reload` | saves everything he has learned and reports the current settings |

## Settings

`config/projectnemesis-common.toml`, every line is explained there. Changes work at once. The most useful ones:

| Setting | Meaning |
|---|---|
| `difficulty` | EASY, NORMAL, HARD, NIGHTMARE: how quick and steady he is. His reach, health and damage never change. |
| `digging`, `building` | whether he may change your world. Chests and other blocks with content are always safe. |
| `peaceAfterWin` | how long he leaves you alone after he has killed you, 60 seconds |
| `minSeconds`, `maxSeconds` | how long he is gone after his death |
| `dreamDecisions`, `dreamCpuShare` | how long he practices and how much of the processor he may use |
| `loadedChunks` | how much land he keeps loaded around him |

## Does he really find you, and does he really learn?

Measured in the real game, on GitHub, with every push:

- **Hunting:** 42 players were hidden in a normal world, about 150 blocks away: on the surface, in closed rooms under the ground and the sea,
  and on towers. He found all of them, after 56 seconds on average.
- **Learning:** he and the players had iron gear, and his reaction time was held at level 1, so only what he learned makes the
  difference. Against the shield he had an axe from the beginning.

| Opponent | Fights won before | After practicing once |
|---|---|---|
| Very good player, fast and precise | 49 of 120 | **74 of 120** |
| Ravager | 1 of 90 | **61 of 90** |
| Iron golem | 85 of 90 | 90 of 90 |
| Player behind a shield | 120 of 120 | 120 of 120 |
| Player who goes for critical hits | 104 of 120 | 107 of 120 |

These are three test runs added up. They differ, because he never practices the same way twice: against the ravager he won 11, 20 and
30 of 30 fights after practicing. The players in this table are programs. How he does against you is something only you can find out.

## Good to know

- He does not mine for diamonds or craft. His gear is a copy of yours, what you give him, or something better he finds on the ground.
- He does not use ender pearls, boats or elytra.
- In creative mode you cannot be hurt, so he only comes and watches you.
- He leaves with the last player and goes on where he was when somebody joins.
- The first fight is his instinct. He gets better after it, and how much depends on how you fight.

How it all works is in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), and what was tested in [docs/CHECKLIST.md](docs/CHECKLIST.md).

## Build and test

Java 17 is needed, Gradle downloads the rest.

| Command | Result |
|---|---|
| `./gradlew build` | the jar in `build/libs`, after the unit tests |
| `./gradlew runClient` | Minecraft with the mod |
| `./gradlew runGameTestServer` | tests inside a running world |
| `./gradlew runGameTestServer -Pproof` | fights before and after learning, takes about half an hour |
| `./gradlew runGameTestServer -Pwild=12` | hunts through a normal world. Another number chooses other places. |
| `./gradlew runPhotoClient` | plays against him in the real client, screenshots in `run-photo` |
| `tools/server-test.sh build/libs/*.jar` | tests the finished jar on a real Forge server |

GitHub does all of this for every push. The jar and the screenshots end up on the branch `test-results`.
