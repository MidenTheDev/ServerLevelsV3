# Server Levels
<div align=center>

[<img src="https://github.com/iuriineves/modding-badges/blob/main/Available%20on%20Modrinth.png?raw=true" width="200"/>](https://modrinth.com/plugin/server-levels)
[<img src="https://github.com/iuriineves/modding-badges/blob/main/Source%20on%20GitHub.png?raw=true" width="200"/>](https://github.com/MidenTheDev/ServerLevelsV3)
[<img src="https://raw.githubusercontent.com/MidenTheDev/NouveauEnchantingV2/refs/heads/master/page_resources/RequiresPaper.png" width="162"/>](https://papermc.io)
[<img src="https://github.com/iuriineves/modding-badges/blob/main/Support%20me%20on%20Ko-Fi.png?raw=true" width="236"/>](https://ko-fi.com/miden)

</div>

<div align=center>
  
![GitHub Release](https://img.shields.io/github/v/release/MidenTheDev/ServerLevelsV3?style=for-the-badge&label=Latest%20Release&color=00B324&link=https%3A%2F%2Fmodrinth.com%2Fplugin%2Fserver-levels%2Fversions)
![GitHub Release](https://img.shields.io/github/v/release/MidenTheDev/ServerLevelsV3?include_prereleases&style=for-the-badge&label=Latest%20Pre-Release)
![Static Badge](https://img.shields.io/badge/Requires%20Version-26.1%2B-GREEN?style=for-the-badge)

</div>






Adds a new system for server owners to add their own leveling and progression systems completely separate from Minecraft's existing leveling system.

## 💹 Custom Leveling Systems:
Using this plugin, you can define your own custom leveling systems. This is done either in-game or in the plugin's data folder (pugins/ServerLevels), where you can configure the name, how players gain exp, the formula that calculates the amount of exp required for each level, etc etc. There is no limit on the number of systems you can create, and using the plugin's API you can define your own custom methods for gaining exp!

The plugin also supports the following plugins to add new ways to gain exp, new milestone rewards, or to otherwise extend the features of the plguin:
|Plugin|Has Support|
|------|-----------|
|Project Korra|✅|
|Nouveau Enchanting|✅|
|Mythic Mobs|✅|
|LuckPerms|✅ (1.1.0)|
|PlaceholderAPI|✅ (1.1.0)|
|ItemsAdder|✅ (1.2.0)|
|CraftEngine|✅ (1.2.0)|
|Oraxen|❌|
|Nexo|❌ (planned)|
|MMOItems|❌ (planned)|
|EliteMobs|❌ (planned)|

## 📁 Setup:
Every level system gets its own configuration file located in plugins/ServerLevels/systems. Creating a new file in this directory creates a new System. By default, the plugin comes with 5 systems: default, mining, farming, artisan and explorer. These show examples of how you can customize the exp gains, multipliers, messaging, and so on. Farming shows harvesting, breeding, taming and shearing; artisan shows smelting, enchanting, trading and vanilla exp; explorer shows advancements, fishing and taming.

If messing with files isn't your thing, you can also manage your level systems in-game using the /ls commands. Doing /ls create will allow you to create a new system, /ls set changes the individual settings, and /ls save saves the edited system. Some complex pieces of each system may require you to make manual edits to the files, though.

Detailed guidance on setting up custom level systems can be found in the [Wiki](https://github.com/MidenTheDev/ServerLevelsV3/wiki).

## 💻 Commands:
|Command|Permission|Description|
|-------|----------|-----------|
|/sl **exp** [set/add/remove] [player] [amount] [system] | serverlevels.commands.[set/add/remove] | Adjusts the exp of the given player in the given system.|
|/sl **level** [set/add/remove] [player] [amount] [system]| serverlevels.commands.[set/add/remove] |Adjusts the level of the given player in the given system.|
|/sl **addSystem** [player] [system] | serverlevels.commands.addsystem | Adds the player to the specified system (if they aren't already in it).|
|/sl **removeSystem** [player] [system] | serverlevels.commands.removesystem | Removes the player from the specified system, deleting their progress.|
|/sl **setMultiplier** [player] [multiplier] [system] | serverlevels.commands.setMultiplier | Sets a multiplier for the specified player (increase/decrease exp gain per-player)|
|/sl **progress** [system]| serverlevels.commands.progress | Checks the progress to the next level of the given level system|
|/sl **progress** [system] [player]| serverlevels.commands.progress.other | Checks the progress of another player in the given system|
|/sl **reload** | serverlevels.commands.reload |Reloads the plugin, loading changes made in all configs and refreshing the database.|
|/sl **pause** [player] [system] | serverlevels.commands.pause |Pauses the given player's exp gain in a system without deleting their progress.|
|/sl **unpause** [player] [system] | serverlevels.commands.pause |Unpauses the given player's exp gain in a system without deleting their progress.|
|/sl OR /ls **booster** [system] **add** [multiplier] [duration]| serverlevels.commands.booster |Creates a global, temporary, exp booster.|
|/sl OR /ls **booster** [system] **list**| serverlevels.commands.booster |Lists all active and queued boosters.|
|/sl OR /ls **booster** [system] **cancel** [position/all]| serverlevels.commands.booster |Cancels the specified booster.|
|/ls **create** [systemName] | serverlevels.commands.create |Creates a new, blank level system with the given name.|
|/ls **set** [system] [setting] [value]| serverlevels.commands.editsystem |Allows you to configure your created Level Systems without editing the configs.|
|/ls **save** [system] | serverlevels.commands.savesystem |Saves any changes made to the specified level system to the levelsystems.yml file.|


## 📒 Planned Features:
- In-game GUI for setting up and customizing Level Systems
- Support for more plugins (See the table above for current and W.I.P plugins).
- EXP bar hijacking to replace the vanilla exp system with your custom one.
- Folia Support

## ❓ FAQ:
#### Q: Where does the V3 come from?
A: This plugin is the 3rd iteration of the Server Levels plugin that I've made. The first version is still available on Spigot on my old account and the GitHub repo is still public on my profile but is archived. V2 Never saw an official release because I was very dissatisfied with the plugin's performance and the quality of the code. V3 is, hopefully, the last time I will feel the need to remake this plugin, as I'm finally satisfied with the state of the plugin and the overall quality and performance.

#### Q: Can you add support for X plugin?
A: Maybe! Check the table above to see if I'm already working on it or planning to work on it, if its not already in the table then feel free to either go to the Issues tab and open a new issue requesting support for the plugin OR join the Discord server and request it there.

#### Q: Can you bring back the yml file data storage?
A: I'd really rather not. Using yml files to store the data for each player is incredibly slow compared to databases. If enough people really want yml storage back, then I will bring it back, but the demand will have to be rather large. 

#### Q: I need help! X Isn't working!
A: Check the relevant Wiki page for the feature that isn't working and make sure your configs are set up properly. If you cannot find the issue yourself, join the Discord server and request support there.
