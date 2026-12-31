# Drop Tracker

A client-side Fabric mod for **Dungeon Realms** that counts your drops, kills, elites, events and damage while you play, in a panel you can move and restyle.

![The drop panel, event timers and a drop popup in game](images/hud.png)

*Screenshots use sample data in a test world.*

> Unofficial fan project. Not made by or affiliated with Dungeon Realms or Mojang.

## Features

- **Drops by tier:** count, drops per hour and drop percentage for T1 to T5, for this session, today or all time.
- **Named elites, Mystic Realmbinders and Fated Tablets:** how many you got, and how many kills since the last one.
- **Drop popup:** shows the item's stats for a few seconds when something drops.
- **Event timers:** countdowns for Hot Zones, Infernal Gateways, Rift Tears and shard reboots, read from chat.
- **Drop history:** every drop with its time, rarity and the monster it came from, when the server says so.
- **Combat page:** damage per second, average hit, crits and procs, by monster and by weapon.
- **Relic test:** compares spawn rates with and without each relic, and shows how sure the numbers are.
- **Low HP energy bar:** the energy bar changes colour when your health is low.

Every line on the panel can be hidden, recoloured or reordered.

## Every menu

All numbers in these pictures are made up. They are **not** real drop rates.

### The panel

Show everything, or only the lines you want. The second picture shows only Tier 5.

| All tiers | Tier 5 only |
|---|---|
| ![Drop panel with all tiers](images/panel.png) | ![Drop panel with only Tier 5](images/panel-t5.png) |

### Settings

Turn each line on or off, change its colour and order, and pick what the numbers mean.

![Settings menu](images/settings.png)

### Move and resize

Drag the panel, event timers and drop popup anywhere. Scroll over one to resize it.

![Move screen](images/move.png)

### Event timers

| Full layout | Compact layout |
|---|---|
| ![Event timers](images/events.png) | ![Compact event timers](images/events-compact.png) |

Choose which events to show, their colours, a minimum level, a sound and more.

![Event timer settings](images/event-settings.png)

### Drop history

Every drop, newest first. Hover over one in game to see its stats.

![List of all drops](images/history.png)

Or totals for each day:

![Drop totals per day](images/history-days.png)

### Combat

**Overview:** damage per second, average hit, and where your damage comes from.

![Combat overview](images/combat.png)

**Procs:** how often each enchantment triggers and how hard those hits are.

![Combat procs](images/combat-procs.png)

**Monsters:** your damage against each monster.

![Combat by monster](images/combat-monsters.png)

**Weapons:** compare the weapons you used.

![Combat by weapon](images/combat-weapons.png)

**Hits:** your last 500 hits, one by one.

![Combat hit by hit](images/combat-hits.png)

### Relic test

**Relics:** spawn rates with and without each relic, and whether it does what it promises.

![Relic comparison](images/relics.png)

**Slimes** and **Binders:** what loot slimes and Mystic Realmbinders dropped for you, and how often.

![Loot slime drops](images/relics-slimes.png)

![Mystic Realmbinder drops](images/relics-binders.png)

**Tablets:** every Fated Tablet you got, where it dropped, and the rate in each place.

![Fated Tablets](images/relics-tablets.png)

### Low HP energy bar

The energy bar above your crosshair changes colour when your health is low. Left is normal, right is below 50% health. You choose the colour and the percentage.

![Energy bar at normal and low health](images/energy-bar.png)

## Install

You need **Minecraft 26.3**, [Fabric Loader](https://fabricmc.net/use/installer/) 0.19.0 or newer, and [Fabric API](https://modrinth.com/mod/fabric-api). Mod Menu is optional.

1. Download the `.jar` from this project's **Releases** page.
2. Put it in your `mods` folder. In the Modrinth app: open your instance, go to Content, and add the file from your computer.
3. Restart the game.

## Use

Press **K** for settings. You can change the key under Controls > Drop Tracker.

| Command | What it does |
|---|---|
| `/droptracker` | Settings |
| `/droptracker move` | Move and resize the panel, popup and timers |
| `/droptracker history` | Drop history |
| `/droptracker events` | Event timer settings |
| `/droptracker relics` | Relic test |
| `/droptracker combat` | Combat page |
| `/droptracker reset` | Start a new session |

The combat page needs the server's damage messages turned on in `/toggles`. The mod keeps them out of your chat unless you choose to show them.

## Is it safe to use?

- **No automation.** It does not click, attack, move, aim, or touch your inventory.
- **Sends nothing.** It has no network code. It only reads what your game already receives, and its commands run inside your game.
- **Your data stays on your PC**, in `config/droptracker/`. Combat logs there can include monster names, your gear and chat lines, so look through them before sharing.

Server rules can change, so check them yourself before using any mod.

## How it counts

- **Drop:** gear you have never held that reaches your inventory with no menu open. Items from banks, shops, trades and loot chests do not count, and neither do pickaxes.
- **Kill:** a monster you hit that dies within 15 seconds.
- **Per hour:** based on active time. The clock pauses after 5 minutes without a kill or drop.

It reads the server's chat messages and on-screen display, so a server update can break parts of it until the mod is updated.

## Problems

Open an issue with your mod version, what you expected and what happened. A screenshot helps.

## Build

`build.ps1` is for Windows and uses files already installed by the Modrinth app and Minecraft Launcher; it downloads nothing. It expects a Fabric 26.3 instance (loader 0.20.1) with Fabric API and Mod Menu:

```powershell
./build.ps1 -Profile "$env:APPDATA\ModrinthApp\profiles\Your Instance"
```

## License

[MIT](LICENSE)