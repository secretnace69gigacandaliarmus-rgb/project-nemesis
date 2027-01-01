# Checklist

Everything is built, there are no phases left. The first table is what the tests check on GitHub for every push, the second one is
what only a person can judge.

## Tested automatically

| What | Where |
|---|---|
| He is a player: size, health, reach, survival mode, name in the player list | `BodyTests`, `PhotoClient` |
| Walking, sprinting and jumping at the speed of a player, falling hurts, hits push him back | `BodyTests`, `FightTest` |
| Never hits from more than 3 blocks, measured from his eyes, from where the other sees him, and on the screen of a real client | `BodyTests`, `PhotoClient` |
| Only the sounds of a player | `PhotoClient` |
| Comes from 300 blocks away through land nobody else keeps loaded | `BodyTests` |
| Finds players in hills, forests, caves and on towers of a normal world | `WildTests` |
| Goes around walls, digs into closed rooms, opens doors, bridges lava, climbs towers, also in the sea | `BodyTests` |
| Gets along on 36 kinds of floors, from slabs, carpets and stairs to beds, trapdoors and cobwebs: hunting, following, fighting, building up and digging down. Uses stairs, ladders and trapdoors in houses | `FloorTests` |
| Swims with the sprint key and comes up to breathe | `BodyTests` |
| Catches somebody who runs around a pillar all the time, and two of them never run after each other forever | `BodyTests`, `FloorTests` |
| Follows into the Nether | `LifeTests` |
| Beats zombies, skeletons, a vindicator, and measures how they fight | `BrainTests` |
| Mobs without attack values stay unknown, bosses are recognized | `BrainTests` |
| Fights, notices habits, copies the player, practices, saves all of it | `BrainTests` |
| Is better after practicing than before, against players and bosses | `ProofTests` |
| Remembers how dangerous somebody really was, so he does not practice against somebody weaker | `MemoryTest` |
| Network, learning rule, rewards, simulator against the numbers of the game | `NetworkTest`, `FightTest`, `LearningTest` |
| Several players are never mixed up, bosses are remembered, damaged data does not stop anything | `MemoryTest` |
| Dies, drops only what he has collected, comes back with his memory | `LifeTests` |
| Leaves with the last player, goes on where he was | `LifeTests`, `server-test.sh` |
| Bodies he has left behind do not stay in the memory of the server | `LifeTests` |
| Brings the same gear as his prey, and an axe against somebody who hides behind a shield | `LifeTests`, `PhotoClient` |
| Eats, picks up only what helps him, and gives up what he cannot reach | `BodyTests`, `LifeTests` |
| Players can sleep although he does not | `LifeTests` |
| Can hurt players where `pvp=false` | `BodyTests` |
| Erasing him deletes his files | `LifeTests` |
| Editor: name, color, skin from a file, HTML code and a real player, gear, template, rights | `EditorTests`, `PhotoClient` |
| All buttons fit in English and German | `PhotoClient` |
| Teams fight each other, nobody hurts a friend, the player who watches in creative mode is left alone | `SquadTests`, `PhotoClient` |
| Without teams everybody fights for himself, and the last one calms down | `SquadTests` |
| Three of them fight one mob together, then go on with what they did before | `SquadTests` |
| Bodyguards keep monsters, players and other Nemesis away, stay close, catch up after a teleport, and break neither houses nor village paths | `SquadTests` |
| Several players are hunted one after the other, players can join teams | `SquadTests` |
| Off: does not move, cannot be hurt, is ignored by monsters. On: hunts again. Alone, by team, for everybody | `SquadTests`, `server-test.sh` |
| Starter kits: making, changing, renaming, copying, deleting and giving them, for everybody, a team or a single one. His inventory can be changed at once | `KitTests`, `PhotoClient` |
| Drinks potions before a fight, throws harmful ones and hits, knows that the undead are different, gets onto a tower with a pearl, holds his totem when it gets dangerous | `TrickTests` |
| Director mode: in and out with game mode and place, also after a crash. Their point of view, also after they have died or gone through a portal. Placing, moving, drawn paths, another body, treasures, bases. Nobody without rights, and nonsense does no harm | `DirectorTests` |
| The same with the mouse and the keys of a real client: select, draw a path, drag and bend it, sliders, menus, his view | `PhotoClient` |
| A giant and somebody half as large find their way and fight | `DirectorTests` |
| Steals a treasure with everything in it, guards it, brings it back. Explosions, logging out and dying cannot destroy it | `MatchTests` |
| Runs from lava, from monsters that are too strong and out of the way of a wave; hides in the ground if it is too wide, digs deeper if something reaches him there, and heals himself | `SquadTests`, `survival-test.sh` |
| Team game, treasure game and survival with waves: countdown, points, a winner, coming back, old orders afterwards | `MatchTests` |
| Boss fight: everybody against the giant, also those from his own team, nobody hurts another one, afterwards he is as he was | `MatchTests`, `PhotoClient` |
| Treasure games with 1 to 5 on each side: both teams attack and defend, and both score | `WarTests`, looked at by hand |
| A guard gets down from a roof without breaking it, and several of them get through a door at once | `MatchTests`, `SquadTests` |
| Every click and every button of the Commander, every command, and nonsense sent by a broken client | `ToolTests` |
| Teams, orders, treasures and the switch survive a restart, worlds of version 1.0 still work | `SquadTests`, `server-test.sh` |
| Two of them with shields finish their fight instead of circling around each other | `ShieldArmTest`, `MeasureTests` |
| With Timeless and Classics Zero: understands all guns, shoots, reloads, never shoots friends, beats a horde | `gun-test.sh` |
| The finished jar on a real Forge server, with a restart and without an error in the log | `server-test.sh` |

## To try yourself

- [ ] Call him in your own world with your usual mods and fight him three times. Is the third fight harder than the first?
- [ ] Look at **Brain** in the editor after each fight. Do the habits describe how you play?
- [ ] Set him on a boss you have trouble with, from vanilla or another mod.
- [ ] Is NORMAL right for you? Otherwise change `difficulty` in the settings.
- [ ] Play with friends on a server: everybody sees the same name and skin.
- [ ] Let two teams with guns fight in a place with cover, a village for example.
- [ ] Start a survival game and then a disaster from another mod. Do they run in a way that makes sense?
- [ ] Mark a chest in your base, order one team to protect it and another one to steal it.
- [ ] Press K while two teams fight for their treasures, and look through the eyes of somebody who carries one.
- [ ] Draw a path for a bodyguard around your house and let it start again at the end.
- [ ] Make a starter kit from the items of your favorite mod.
- [ ] Start a boss fight and take part in survival mode.

## Known limits

- He does not mine, craft or trade to get better gear. He copies yours, uses what you give him and picks up better things.
- He does not use boats or elytra, and no beds, crystals, buckets or TNT as weapons.
- What a modded item does when it is used he does not know. He uses weapons, armor, food, potions, blocks and tools of other mods, because
  the game itself says what they are.
- A giant plans his way as if he were as large as a player, so he sometimes gets stuck at a low ceiling for a moment and then digs.
- His hand in director mode is drawn by the renderer of the game. If a mod draws its items in its own way and fails there, the view goes on
  without the hand.
- He has to hold his breath: a room more than about 20 blocks below the surface of the sea is out of his reach.
- Attacks he has never seen, like the sonic boom of a Warden, hit him at least once. Practice does not include special effects of
  modded bosses, only damage, reach, rhythm, projectiles, area attacks and speed.
- He counts as a player on a server, but brings his own place, so nobody finds the server full because of him.
- A treasure that somebody carries is back at its place after the world was closed. A game does not go on in the next session.
- He does not drive vehicles and does not use grenades or the melee attack of guns.
- Weapons of other gun mods are ordinary items for him.
- If the server is busy, he practices more slowly.
