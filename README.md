# Project Nemesis

A second player joins your world, and he is only there for you. He always knows where you are, he plays by the same rules as
you, and after every fight he is harder to beat. Call several of them, and they fight each other in teams, guard you, steal from
each other, gang up on a giant, or try to survive whatever you send at them. In director mode you fly above all of it, look through
their eyes and change whatever you like.

For Minecraft **1.20.1** with **Forge 47**. No other mod, no account and no internet connection is needed. If
[Timeless and Classics Zero](https://modrinth.com/mod/timeless-and-classics-zero) is installed, he uses its guns.

![Nemesis next to a player](docs/nemesis.png)

## What he does

- **He is a player.** Same size, same speed, 20 health, hunger, the sounds of a player, a name in the player list. No extra
  reach, no extra damage.
- **He finds you everywhere.** He knows where you are at any distance and in any dimension, and he keeps his own land loaded. Walls
  get dug through, ravines get bridged, towers get climbed. If you run around a tree, he waits for you on the other side.
- **He uses what he has.** Shield, bow, golden apples, potions to drink and to throw, ender pearls, and a totem when it gets dangerous.
- **He learns.** He watches how you fight, builds a copy of you in his head and fights about 1500 times against it. The same goes for
  every mob and every boss he meets, also from other mods.
- **He comes back.** If you kill him, he thinks about it for a minute or more and joins again.
- **He brings the same gear as you**, so the fight is even. If he remembers that you hide behind a shield, he brings an axe. You can
  also choose his gear yourself.

## Install

Put `projectnemesis-forge-1.20.1-1.2.0.jar` into the `mods` folder and take the old one out. On a server, the server and every player
need it. Worlds from version 1.1 go on as they are. Worlds from version 1.0 do as well, only what he has practiced there does not fit into
his larger brain, so he practices it again by himself.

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

## The Commander

![The screen of the Commander](docs/commander.png)

One tool for everything that several of them can do together. Take it from the creative tab, or craft it (Challenge for Nemesis, compass,
red dye and blue dye, in any order). It needs creative mode or operator rights. Right-click into the air, or press **N**, and its screen
opens:

- **Nemesis**: everybody one by one. Give an order, put him into a team, choose his gear, look into his inventory, call him here, switch
  him off, edit him, send him away.
- **Teams**: up to 8 teams with a color, a name, gear (one of your starter kits, their own, the same as you have, iron, diamond,
  netherite, or something else every time), a base, and members. Players can be members as well.
- **Games**: games with rules, points, a clock and a winner.
- **Kits**: your own starter kits.
- **Everybody: on / off**: the switch at the top right.

The most important things also work with a click:

| Click with the Commander | What happens |
|---|---|
| Right-click a mob or a boss | All of them attack it together |
| Right-click a player | They become his bodyguards |
| Sneak and right-click a player | They hunt him |
| Right-click a Nemesis | Opens his page |
| Sneak and right-click a Nemesis | Switches him off or on |
| Sneak and right-click a block | Makes it a treasure, or an ordinary block again |

Whom the clicks are meant for is whoever you have selected in the screen: everybody, one team or a single one.

### Starter kits

![The editor for starter kits](docs/kit.png)

A starter kit is an inventory you put together yourself. The list has every item of the game and of all your mods, with a search.
Shift-click puts something into the kit or takes it out, the mouse wheel changes how many, and an enchanted book enchants whatever you
click with it, also far beyond what is possible in survival. *Copy mine* takes what you have with you.

Kits are saved on your computer (in `config/projectnemesis/kits`), so you have them in every world. Give one to everybody, to a team or to
a single one. Four examples are there from the beginning.

*Inventory* opens the same editor for what somebody has with him right now.

### Orders

| Order | What they do |
|---|---|
| Hunt players | Go after a player, or after whoever is closest. In multiplayer your friends are not safe either. This is what they do without an order. |
| Fight each other | Every team against every other. Whoever has no team fights against everybody. |
| All against one | One mob, boss or player for all of them. When it is dead, they go on with what they did before. |
| Bodyguards | Stay with a player and fight whatever attacks him, also another Nemesis. They use doors and do not break into your house. |
| Protect a treasure | Keep everybody else away from it, and bring it back if it was stolen |
| Steal a treasure | Get it and bring it to their base. Without a base they run away with it. |
| Protect and steal | Both at once: some stay with their own treasure, the others go for that of the enemy |
| Survive | Stay alive: fight together if they are strong enough, run if not |
| Do nothing special | Walk around and only defend themselves |

Players in creative or spectator mode are left alone, so you can watch.

### Treasures

Any block can be a treasure, also a chest with everything in it. A thief needs three seconds, then he carries it over his head and glows,
so everybody sees who has it. If he dies, it lies on the ground: thieves pick it up again, guards bring it back by touching it. It
cannot get lost, not even in an explosion. You can steal and guard as well.

A team plans together. Some guard, some attack from the side and not one by one, whoever carries a treasure gets an escort, and if their
own is stolen, somebody cuts off the thief on his way home. While the other team has your treasure, theirs does not score for you: first
get yours back. If nobody gets hold of a treasure for a while, both sides risk more, until nobody stays at home anymore.

### Games

| Game | Who wins |
|---|---|
| Team battle | The team with the most kills |
| Everybody for himself | The one with the most kills |
| Treasure | One team guards, the others steal. If two teams have a treasure each, both do both. |
| Boss fight | One of them becomes a giant, about as strong as all the others together. Everybody else fights against him, you as well if you are in survival mode. |
| Survival | Who stays alive longest: against waves of monsters, waves of any mob you like (also from other mods), or whatever is dangerous in your world |

Everybody starts healthy and with new gear, the dead ones come back after six seconds if you want that (in a treasure game after eleven).
Afterwards all of them do again what they did before.

**With other mods:** order *Survive* or start a survival game without waves, then let the disaster loose. They do not know any other mod by
name. They judge monsters by their strength, stay away from places where something has hurt them, and run from large things that
move without being alive, from rising water and from spreading lava. If something huge is too fast and too wide to get out of its way,
or if it comes from the sky like hail and meteors, they dig a hole, close it above their heads, heal themselves, dig deeper if something
reaches them, and come out again when it is over.

## Director mode

![The director mode: everybody with his path, and a path that was drawn by hand](docs/director.png)

Press **K**, or *Director mode* in the Commander, or type `/nemesis director`. You fly like a spectator, but with a menu around the world.
It needs creative mode or operator rights. When you leave, you get your game mode back, and if you were in survival also your place.

| You want to | Do this |
|---|---|
| look around, fly | hold the right mouse button, use the keys for walking. **F**: fly without a pointer, like a normal spectator |
| know how somebody is doing | click him, or his name on the left: health, food, armor, chance to win, order, where he is going |
| see where they are going | the lines on the ground. *Paths* shows them for everybody |
| **see what he sees** | **V**. You get his hand, his hotbar, his health, and the keys he presses. Left and right arrow: the next one |
| change somebody at once | *Body*: health, most health, size, speed, strength, hunger, immortal. *Orders*: order, team, character, gear, inventory, skin |
| **change his path** | drag the line in front of him to another place, or *Path*: every click adds a point. At the end he goes on as before, stays there, or starts again |
| place new ones | *Place*: choose team and starter kit, then click. They can wait until you press *Go!* |
| move somebody, give an order | right-click a place, a mob, a player or another Nemesis |
| make treasures and bases | *Treasure*, *Base*, then click |

Shift-click or a frame around them selects several. **H** hides the menu, **C** brings you to him, **Esc** goes back one step.

A path comes before every order. On the way he only fights whoever attacks him or stands in front of him.

![Through his eyes](docs/his_view.png)

## Guns

With **Timeless and Classics Zero** they aim, shoot, reload and take cover. If you carry a gun, a Nemesis who hunts you brings the same
one. To arm a whole team, put guns and ammunition into a starter kit. They use the rules of the gun mod: magazines, recoil and
spread count for them as well, guns of gun packs work, and nobody shoots his own team.

Tested with the versions 1.1.4, 1.1.6, 1.1.7 and 1.2.0 of the gun mod.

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
| `/nemesis off`, `/nemesis on` | switches everybody off or on. Nobody is deleted: they stand still, and nothing can happen to them. With a name or a team only those, for example `/nemesis off red` |
| `/nemesis order <who> <order> [target]` | an order for `all`, a team or a single one, for example `/nemesis order all battle` or `/nemesis order red guard Alex` |
| `/nemesis team list`, `new`, `split <number>`, `remove`, `base`, `join`, `leave` | teams |
| `/nemesis game start <game> [minutes]`, `stop` | games |
| `/nemesis kit list`, `save <name>`, `delete <name>`, `give <who> <name>`, `gear <who> <set>` | starter kits. `save` makes one of what you have with you |
| `/nemesis director` | director mode on or off |
| `/nemesis menu` | opens the screen of the Commander |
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
| `mostAtOnce` | how many of them can be in a world at the same time, 16 |
| `commanderForEveryone` | whether players in survival mode may use the Commander |
| `guardsCatchUp` | whether bodyguards who were left behind appear next to you, like wolves do |
| `treasureDistance` | how far away a treasure counts as stolen if the thief has no base, 60 blocks |

## Does he really find you, and does he really learn?

Measured in the real game, on GitHub, with every push:

- **Hunting:** 42 players were hidden in a normal world, about 150 blocks away: on the surface, in closed rooms under the ground and the sea,
  and on towers. He found all of them, after 59 seconds on average.
- **Learning:** he and the players had iron gear, and his reaction time was held at level 1, so only what he learned makes the
  difference. Against the shield he had an axe from the beginning.

| Opponent | Fights won before | After practicing once | After practicing twice |
|---|---|---|---|
| Ravager | 0 of 120 | 35 of 120 | **76 of 120** |
| Iron golem | 107 of 120 | 120 of 120 | 120 of 120 |
| Very good player, fast and precise | 130 of 160 | 131 of 160 | |
| Player behind a shield | 158 of 160 | 160 of 160 | |
| Player who goes for critical hits | 152 of 160 | 154 of 160 | |

These are four test runs added up. Between two practices he fights again and finds out more, for example that a ravager roars at whoever
blocks its bite. The players in this table are programs, and his instinct already beats most of them: version 1.0 won 49 of 120 fights
against the very good one before it practiced. There is not much left to learn from them, a practice that does not clearly help is
forgotten, and small differences are luck. How he does against you is something only you can find out.

## Good to know

- He does not mine for diamonds or craft. His gear is a copy of yours, what you give him, or something better he finds on the ground.
- He does not use boats or elytra. How he uses potions, pearls and totems are fixed rules, he does not learn that.
- In creative mode you cannot be hurt, so he leaves you alone and does what he was told, or takes a walk.
- When two of them fight each other, none of them can hold up his shield for more than one and a half seconds if nothing hits it.
  Otherwise they would circle around each other forever. Against you and against monsters he may hold it as long as you may.
- A monster that is far too strong for his gear is not beaten after practicing once. He gets closer with every fight, and better gear or
  a friend helps him as much as it helps you.
- Every Nemesis thinks like a player, so many of them need a fast computer. Sixteen in one fight cost the test server 5 to 8 of the 50
  milliseconds it has for every tick.
- He leaves with the last player and goes on where he was when somebody joins.
- A giant is more than 2 blocks high. He does not fit through doors, and digs his way if he has to.
- To get down he digs through any floor, except through chests and other blocks with something in them.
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
| `./gradlew runGameTestServer -Pmeasure` | repeats a few situations many times and writes down what happens |
| `./gradlew runGameTestServer -Psuite=floors` | hunts, follows, fights, climbs and digs on everything people build floors of |
| `./gradlew runGameTestServer -Psuite=war` | 18 treasure games with 1 to 5 on each side, and writes down who did what |
| `tools/server-test.sh build/libs/*.jar` | tests the finished jar on a real Forge server |
| `tools/gun-test.sh` | tests it together with the real gun mod, see the first lines of the file |
| `tools/survival-test.sh` | tests how they survive the disasters of other mods, see the first lines of the file |

GitHub does all of this for every push, except the measuring and the treasure games. The jar and the screenshots end up on the branch `test-results`.
