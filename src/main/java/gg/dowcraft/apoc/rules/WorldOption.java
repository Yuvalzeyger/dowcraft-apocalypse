package gg.dowcraft.apoc.rules;

import java.util.List;

/** The Minecraft side of the match settings: things UA has no rule for. */
public enum WorldOption {
    DISTANCE("Distance between armies", "How far away the enemy armies start, in blocks. 300 is the mod's own distance.", Type.LOG, 300, 200, 50000, true, 300),
    POINT_SPREAD("Point spread", "How far out the capture points lie. Automatic spreads them over the land between the armies.", Type.CHOICE, 0, 0, 2, true, 1, "Automatic", "Close to the start", "Far and wide"),
    RANDOM_DISTANCE("Random start distances", "Every army starts at its own random distance, anywhere from 200 to 50,000 blocks away, and at least 160 from each other. The distance above is ignored.", Type.TOGGLE, 0, 0, 1, true, 0),
    POINT_DENSITY("Point density", "How many capture points the map gets when the war begins. With armies 300 blocks apart: 1 is about 5 points, 2 about 10, 3 about 15, 4 about 30, 5 about 50. A bigger map gets more: twice as many at 1,200 blocks, three times at 2,700, at most five times. The Nether and the End follow the same scale.", Type.NUMBER, 3, 1, 5, true, 3),
    OUTER_POINTS("Nether and End points", "Capture points in the Nether, rich in power, and in the End, rich in relics.", Type.TOGGLE, 1, 0, 1, false, 1),
    GOLEMS("Village golems", "Two iron golems guard every village and attack whoever tries to take its point. A Village Post can recruit two more.", Type.TOGGLE, 1, 0, 1, false, 0),
    RARE_RELICS("Relics at rare places", "Relic points only lie at things that are rare in Minecraft: ancient cities, strongholds, woodland mansions, pillager outposts, ocean monuments on dry ground, and rare landscapes such as mushroom fields, ice spikes, stony and jagged peaks, cherry groves and eroded badlands. In the Nether: fortresses and bastions; in the End: End cities. Off: anywhere.", Type.TOGGLE, 1, 0, 1, true, 0),
    END_CRITICAL("Critical points in the End", "Critical points only lie in the End, one for each army. Tier 5 needs one, as in UA, for you and for your enemies. Nobody can build near them.", Type.TOGGLE, 1, 0, 1, true, 0),
    END_LORD("C'tan in the End", "The Nightbringer and the Deceiver walk the dragon's island with her. Each returns ten days after he falls and leaves two Honours.", Type.TOGGLE, 1, 0, 1, false, 0),
    NETHER_KEEPS("Daemon strongholds", "Daemons and turrets that belong to nobody hold the Nether's fortresses and bastions together with the mobs there. Better loot.", Type.TOGGLE, 1, 0, 1, false, 0),
    NETHER_GIFT("Warp favour", "Chaos and Chaos Daemons get a Nether gate at their first Headquarters. Every building or point they hold in the Nether makes everything 2% cheaper, income 3% higher and troops 1% tougher. It counts up to ten, so 20%, 30% and 10% at most.", Type.TOGGLE, 1, 0, 1, false, 0),
    DAEMONS("Roaming daemons", "Bands of daemons wander the Nether.", Type.TOGGLE, 1, 0, 1, false, 1),
    CHAOS_NETHER("Chaos starts in the Nether", "If Chaos is an enemy, its main base stands in the Nether and earns extra. It opens warp gates in the Overworld, comes closer each time, and builds its way back.", Type.TOGGLE, 0, 0, 1, true, 0),
    ENEMY_AI("Enemy commander", "The computer players. Each enemy army earns its own income and decides what to build, train and research, which points to take, and when to raid, attack, defend or help an ally, with the numbers of UA's Apex AI. Off: enemies only grow and raid by a clock.", Type.TOGGLE, 1, 0, 1, false, 0),
    WITS("How clever enemies are", "Recruits walk up to your front door. Soldiers come from the side, at night and after your generators. Captains lay ambushes and minefields, build forward camps and forts, attack from two sides and draw you away. Warlords also dig tunnels into your base. From Soldiers up they remember, over all your worlds, what worked against you.", Type.CHOICE, 3, 0, 3, false, 0, "Recruits", "Soldiers", "Captains", "Warlords"),
    MODEL("Language model", "A language model on your computer (Ollama, LM Studio) decides for the enemy commanders. UA's Apex AI always does the fighting itself; the model gives it orders. One mind: the same model plans battles and base together, and answers twice as fast. War mind and Minecraft mind: the first leads the war by the Apex rules, the second runs the Minecraft side: what the commander himself gathers and builds, forts, mines and new bases. Each is told what the other wants. They can be two different models: builder_model in config/dowcraft-apocalypse-ai.json. Without a model all armies think for themselves. State: /ai.", Type.CHOICE, 1, 0, 2, false, 0, "Off", "One mind per army", "War mind and Minecraft mind"),
    COMMANDERS("Who leads the enemy", "In person: commanders walk the land as real players, every one whose base is awake near you. Only UA's computer player: no commander to meet, workers build the bases as in UA. Some: the nearest few, as many as the next rule says.", Type.CHOICE, 0, 0, 2, false, 0, "Commanders in person", "Only UA's computer player", "Some commanders"),
    BODIES("Commanders you can meet", "For \"Some commanders\": this many of the nearest enemy commanders walk the world as real players: they chop, mine, craft, wall in their Headquarters and shoot. Kill one and his army does without him for six minutes. 0: commanders stay unseen. Each one costs speed.", Type.NUMBER, 2, 0, 6, false, 0),
    CHARACTER("Personalities", "Normal: every enemy plays by UA's Apex AI. By race: Orks rush, Eldar strike and vanish, Imperial Guard dig in with tanks, Necrons take their time. Characters change a little from war to war, and those who do well come back.", Type.CHOICE, 0, 0, 1, false, 0, "Normal (Apex AI)", "By race"),
    TALK("Talk to enemy commanders", "Write @ and a name in chat, or use /talk: ask for a truce, hire them against somebody else, or threaten them. They want Requisition for it. A language model makes them answer in their own words; without one they use the lines of their race. Shooting at them ends a truce.", Type.TOGGLE, 1, 0, 1, false, 0),
    NEWS("War news", "Off: attacks come without warning. On: a message when an army marches on you or attacks, with the place.", Type.TOGGLE, 0, 0, 1, false, 0),
    TRAITS("What races do by nature", "As UA's files say: Chaos and Daemon buildings frighten enemies and heal their own, Tyranid buildings give synapse, icons, shrines and shields work on everybody near.", Type.TOGGLE, 1, 0, 1, false, 0),
    GARRISON("Squads in buildings", "As in UA: Imperial Guard bunkers and Headquarters shoot once squads man them, Webway Gates, Tunnel Warrens and tunnels bring squads out at any other one. Enemy armies do it too: when you come near, squads run into their bunkers, and half the men stay outside. In the army panel look at the building and press Get in; sneak and use an empty hand on it to call them out, or to go through yourself.", Type.TOGGLE, 1, 0, 1, false, 0),
    LEADERS("Leaders join squads", "As in UA: commanders, Commissars, Priests, Psykers, Apothecaries and the like can join a squad, move and fight with it, and share its courage.", Type.TOGGLE, 1, 0, 1, false, 0),
    VOICES("Unit voices", "Every unit speaks with its own lines from UA: when picked or ordered, trained, fighting, losing heart, taking a point, using an ability or dying.", Type.CHOICE, 2, 0, 2, false, 0, "Off", "Only your army", "Everyone near"),
    ENEMY_HP("Health of what you look at", "A bar with the name, army and health of the soldier, vehicle or building in your sights, friend or foe. For soldiers also the morale of the squad and how many they are.", Type.TOGGLE, 1, 0, 1, false, 0),
    TAUNTS("Enemy commanders talk", "Enemy commanders write to you now and then: to be paid for peace before they attack, and with a language model also to boast.", Type.TOGGLE, 1, 0, 1, false, 0),
    SCRIPT_TIME("Time of the special rules", "One slider for every clock in the win conditions and special rules: how long you must hold, when a wave, nuke or bonus comes, how long an effect lasts. At 0.5x the 10 minutes of Build an Empire are 5, at 10x they are 100.", Type.TIMES, 1, 0.25, 20, false, 1),
    RACE_WAYS("Each race fights its own way", "Computer armies reach for the tricks of their race: Tyranids come up from below, Dark Eldar raid at night and are stronger then, Tau never brawl, Orks, Tyranids, Daemons and Dark Eldar take home part of what they destroy, and so on.", Type.TOGGLE, 1, 0, 1, false, 0),
    UA_TACTICS("UA's own tactics files", "Enemy squads that meet you run the scripts UA's AI uses for each kind of squad: which ability to use on whom, which squad a leader joins, when to fall back.", Type.TOGGLE, 1, 0, 1, false, 0),
    AI_INCOME("Other armies: income", "Times what all other armies earn. Higher is harder. From about 5x on they field so much that it can lag.", Type.TIMES, 1, 0.25, 5, false, 1),
    PEACE("Peace at the start", "Minutes in which enemy armies leave you alone. At 0 it is all up to their own judgement.", Type.NUMBER, 0, 0, 120, false, 0),
    ALLIES("Allies help you", "Armies that have a truce with you defend your base, join your attacks and share resources. /aid sends them some of yours. Off: no truces with you at all.", Type.TOGGLE, 1, 0, 1, false, 0),
    WILD("Monsters go for your points", "Minecraft's monsters, wild hounds and roaming daemons take points back and attack listening posts and turrets. They leave other buildings alone.", Type.TOGGLE, 1, 0, 1, false, 0),
    EXPANSION("New enemy bases by the clock", "Not needed for a normal war. On top of what the enemy commanders decide, a new enemy base simply appears every few days, wherever there is room.", Type.CHOICE, 0, 0, 3, false, 0, "Off", "Slow (every 5 days)", "Normal (every 2 days)", "Fast (every day)"),
    ENEMY_BASES("Bases of an enemy army", "How many bases each enemy commander may have. Once it holds land and can pay for another Headquarters, it sends out a builder with an escort. Stop him on the way and there is no base.", Type.NUMBER, 4, 1, 12, false, 1),
    ENEMY_GROWTH("Enemy building speed", "How fast enemy commanders finish what they have paid for.", Type.TIMES, 1, 0.25, 8, false, 1),
    ENEMY_BUILDINGS("Largest enemy base", "How many buildings an enemy base can have.", Type.NUMBER, 9, 2, 30, false, 9),
    EXTRA_ARMIES("Second armies", "This many more enemies on top of the ones you pick, each the second army of a race. Every army is its own side, whatever its race. 12 makes 24 armies with yours.", Type.NUMBER, 0, 0, 12, false, 0),
    FRIENDS("Armies on your side", "This many armies start as your allies. You can change every alliance later: army panel, Alliances.", Type.NUMBER, 0, 0, 12, false, 0),
    UNITED("Enemy armies", "Whether the other armies fight each other, work together against you, or make alliances against whoever is strongest. That can be you, or you can be offered a truce. Fixed teams stay together to the end. In changing teams a beaten army may go over to the stronger side.", Type.CHOICE, 2, 0, 4, false, 0, "Everyone for themselves", "All against you", "Make alliances", "Fixed teams", "Changing teams"),
    SIDES("Number of teams", "For fixed and changing teams. You are in the first one, with the armies on your side; the others are split evenly.", Type.NUMBER, 3, 2, 8, false, 0),
    RAID_TARGET("What raids attack (clock)", "Only for raids by the clock. They can go for your capture points, your Headquarters, or either.", Type.CHOICE, 2, 0, 2, false, 0, "Capture points", "Headquarters", "Both"),
    RAID_SPEED("Raids by the clock", "Not needed for a normal war. Surprise raids that come by a timer, on top of what the enemy commanders decide. 1 is one every 3 to 5 minutes, 0 is none.", Type.TIMES, 0, 0, 8, false, 1),
    RAID_SIZE("Raid size (clock)", "Only for raids by the clock: times the normal 4 to 6 troops.", Type.TIMES, 1, 0.5, 10, false, 1),
    RAID_GROWTH("Raids grow with you", "Raids get bigger as your army and the world get older.", Type.TOGGLE, 1, 0, 1, false, 0),
    RAID_SURVIVAL("Raids in Survival mode", "The mod only sends invasions in Survival. This adds the normal raids too.", Type.TOGGLE, 1, 0, 1, false, 0),
    RAID_NIGHT("When raids come", "Limit attacks to a part of the day.", Type.CHOICE, 0, 0, 2, false, 0, "Any time", "Only at night", "Only by day"),
    INVASION_DAY("First invasion (Survival)", "The day the first big invasion can come.", Type.NUMBER, 5, 0, 60, false, 5),
    SETTLEMENTS("Settlements (Survival)", "How many settlements the world has. Times the normal amount.", Type.TIMES, 1, 0, 3, false, 1),
    ARMY_CAP("Army limit", "Dawn of War's limit on squads and vehicles. It starts at UA's number and grows with research, your tier and vehicle buildings. The two sliders below change it.", Type.TOGGLE, 1, 0, 1, false, 0),
    MY_CAP("Your side: army limit", "Times the squads and vehicles your side may have. Above 3x big battles can lag.", Type.TIMES, 1, 0.25, 10, false, 1),
    FOE_CAP("Other armies: army limit", "Times the squads and vehicles every other army may have. Above 2x big wars can lag.", Type.TIMES, 1, 0.25, 10, false, 1),
    MORALE("Morale", "Squads under heavy fire lose heart. Broken troops run faster but hardly hit anything. Necrons never break.", Type.TOGGLE, 1, 0, 1, false, 0),
    TRAIN_TIME("Training takes time", "Units take UA's own time to train. Off: they appear at once.", Type.TOGGLE, 1, 0, 1, false, 0),
    UA_STATS("UA health and damage", "Every unit gets UA's own health, weapons and armour, measured against one Space Marine: 28 health and 6 damage, a bit weaker than an enderman. Everything else keeps UA's proportions to him. Off: the mod's own simpler numbers.", Type.TOGGLE, 1, 0, 1, false, 0),
    BATTLE_LENGTH("Battle length", "How many hits soldiers and vehicles take from each other before they die. 1x: a fight between two squads is over in seconds. 2x: everybody lasts twice as long, and so on; about 9x feels like UA. Only for fights between armies. How long the whole war takes is up to Pace of the war.", Type.TIMES, 2, 0.25, 20, false, 2),
    ARTILLERY("Longest gun range", "The furthest any gun can shoot, in blocks. UA's artillery reaches 128 on this scale.", Type.NUMBER, 128, 24, 160, false, 24),
    GLOBAL_REACH("Global powers", "Where orbital strikes, drop pods and other powers that reach across the world can be aimed. Your troops chart the land they walk through; the war map shows it.", Type.CHOICE, 1, 0, 2, false, 0, "Anywhere", "Mapped land", "300 blocks from your buildings"),
    ZONE_SIZE("Control area size", "You can build and gather only in the bubble around a Headquarters (100 blocks) or listening post (50 blocks). Times that size; 0 turns the limit off.", Type.TIMES, 1, 0, 5, false, 0),
    BLOCK_COST("Buildings and tiers cost blocks", "Buildings also need real blocks of the race, more and rarer the dearer they are. So does every new tier, and every research that costs 2,000 or more in UA. An example at 1x, Space Marines: a cheap building 8 stone, a big one 32 stone, 8 iron blocks and a gold block; Tier I 16 stone and 4 iron blocks, Tier V 6 gold blocks, 4 diamond blocks and a netherite block. Off: only Requisition and Power.", Type.CHOICE, 1, 0, 3, false, 0, "No blocks", "Buildings", "Buildings and strong units", "Buildings and all vehicles"),
    BLOCK_SCALE("How many blocks", "Times the blocks that buildings, tiers, research and units cost. At 1x an early big building takes about 32 blocks, at 6x about 200. Metal and gems grow slower than stone and wood.", Type.TIMES, 1, 0.25, 20, false, 1),
    WEATHER("Weather and high ground", "Rain, snow and storms slow troops and tanks and shorten their sight, and fire weapons do less in the rain. Necrons, Daemons and Tyranids don't mind. Shooting down from high ground does 15% more, shooting up 12% less.", Type.TOGGLE, 1, 0, 1, false, 0),
    RARE_GIFTS("Rare places give something", "A relic point at a pyramid, temple, outpost, mansion or another rare place gives its holder something of its own, such as more Requisition or faster research. You read what when you find it.", Type.TOGGLE, 1, 0, 1, false, 0),
    WORKER_STEPS("Workers learn", "Workers start with wood and UA's building work. Five upgrades at the Headquarters (K), one for each tier, teach them stone, iron, land work, storage, machines and in the end diamonds. Each race learns its own way. Off: they know everything from the start.", Type.TOGGLE, 1, 0, 1, false, 0),
    CAPTURERS("Only some units capture points", "As in UA: a point is captured by squads that can capture in UA, and by every commander. If you play a soldier who can't, you can't either. Off: everybody captures. Computer armies are not affected.", Type.TOGGLE, 1, 0, 1, false, 0),
    HQ_RISE("Each Headquarters costs more", "Percent a new Headquarters costs more than your last one. 0: UA's own rise.", Type.NUMBER, 30, 0, 200, false, 0),
    WORKERS_PER_HQ("Workers for each Headquarters", "How many workers each Headquarters of yours supports. 0: the number of the base mod, whatever you have.", Type.NUMBER, 4, 0, 20, false, 0),
    XP_BANK("Experience bank and enchanting", "Eldar, Inquisition, Sisters, Space Marines and Chaos can store their Minecraft levels in the Headquarters and take them out again (Worker Remote, Powers); Dark Eldar from the fourth worker upgrade. Their workers enchant what you hold for banked experience and lapis.", Type.TOGGLE, 1, 0, 1, false, 0),
    SOUL_POWERS("Dark Eldar: Minecraft soul powers", "Five more soul powers, one with each tier (Worker Remote, Powers): potion effects over a wide area for souls.", Type.TOGGLE, 1, 0, 1, false, 0),
    DAEMON_ECONOMY("Daemons live off raids", "What Daemons kill becomes experience in their bank. A dead villager gives 2 emeralds, and when the last one of a village dies, everything they were trading. Experience buys things (Worker Remote, Powers), each dearer than the last. From the third worker upgrade a Lost Soul can possess a weak enemy soldier.", Type.TOGGLE, 1, 0, 1, false, 0),
    POTIONS("Potions count for soldiers", "Strength and Weakness change what soldiers and vehicles do with their weapons: 30% for each level.", Type.TOGGLE, 1, 0, 1, false, 0),
    POTION_DROPPER("Potion dropper", "A support vehicle with splash or lingering potions in its chests throws one every 8 seconds: harmful ones at enemies within 12 blocks, the others at hurt friends.", Type.TOGGLE, 1, 0, 1, false, 0),
    BIOME_GATHER("Workers bring what the land has", "Now and then workers also bring something of the biome their Headquarters stands in: sand and cactus in the desert, clay in the swamp, bamboo and cocoa in the jungle, and so on.", Type.TOGGLE, 1, 0, 1, false, 0),
    BUILDER_LEADERS("Builder leaders", "Techmarines, Hellsmiths, Meks and their like: workers within 16 blocks of one work a quarter faster, and within 24 blocks of one who builds you can place turrets and walls outside your control area. If you play one, right-click a damaged or unfinished building with an empty hand. That they build and repair comes from UA in any case.", Type.TOGGLE, 1, 0, 1, false, 0),
    MINING("What workers can gather", "Workers bring wood, stone, coal and iron. With your tier: wood and stone from the start, coal from tier 1, iron from tier 2. The rest you mine yourself.", Type.CHOICE, 0, 0, 3, false, 0, "Everything", "More with your tier", "Wood and stone", "Only wood"),
    TRADE_ROUTES("How trade goods travel", "At once: a deal is done the moment you agree. By road: each side's goods drive from Headquarters to Headquarters in a transport and can be ambushed on the way; the items it carried lie where it died. Eldar and Dark Eldar shorten the way through their gates. By air: an aircraft brings them, as before.", Type.CHOICE, 1, 0, 2, false, 0, "At once", "By road", "By air"),
    MC_SKILLS("Soldiers are handy in Minecraft", "The soldier you play brings a knack of his own: Scouts fall softly, Terminators don't burn, Techmarines mend your tools, Necrons never hunger, and so on. The codex says which.", Type.TOGGLE, 1, 0, 1, false, 0),
    PORTAL_FOLLOW("Your troops follow you through portals", "When you step through a Nether or End portal, your own soldiers, workers and vehicles within 24 blocks come along three seconds later.", Type.TOGGLE, 1, 0, 1, false, 0),
    PORTAL_TANKS("Tanks fit through portals", "Vehicles and monsters too big for a portal are carried through with you too. Off: only what is at most 2 wide and 3 high.", Type.TOGGLE, 1, 0, 1, false, 1),
    CORPSES("The fallen stay on the field", "A dead soldier lies where he fell for five minutes (a wisp of ash marks the place). Some armies use the bodies: Tyranids and Kroot eat and heal, Dark Eldar take what is left of the soul, Necrons rise again near a Lord, Tomb Spyder or Monolith, Orks loot scrap, Sisters give their own the last rites for Faith. Workers on the job Bodies clear them away. Daemons leave nothing.", Type.TOGGLE, 1, 0, 1, false, 0),
    BIOMASS("Tyranids live on biomass", "A Tyranid player's swarm eats: once a minute every creature, monster and hive takes its share of the biomass. Rippers bring it from grass and bodies, kills bring more. At nothing the swarm starves: its creatures deal a fifth of their damage and take far more, hives and other income work at a fifth of their speed, and all food counts double until the next meal time. The numbers are on the sheet BIOMASS.md.", Type.TOGGLE, 1, 0, 1, false, 1),
    WORKER_FEATS("Workers' special skills", "What the worker upgrades give besides numbers: Chaos Forced Labor, the Sisters' hidden Servitors, Scarab guards, Tau drones that hop, Gretchin mines, and the like. Off: only the plain bonuses.", Type.TOGGLE, 1, 0, 1, false, 0),
    TITAN_GUNS("Titans use all their weapons", "A titan or other superheavy fires every gun UA gives it, each at its own target, and tramples what stands under it. Off: one gun, as in the base mod.", Type.TOGGLE, 1, 0, 1, false, 0),
    BOSS_COUNT("How many bosses", "Times the usual number of champions that roam the world. 0: none.", Type.TIMES, 1, 0, 5, false, 1),
    BOSS_PRIZE("What a boss leaves", "An Honour is an item: use it on any commander that has wargear and he rises one level at once, with all the wargear of that level for free. Where he has to choose between pieces, a window opens. While bosses leave Honours, levels and wargear come ONLY from Honours. With no bosses, or with Resources or Relics as the prize, you buy levels and wargear at the prices of UA, as in UA.", Type.CHOICE, 0, 0, 3, false, 0, "An Honour", "An Honour and more resources", "Resources only", "Relics"),
    DETECT("Seeing mines and hidden units", "How close you must be, in blocks, to see enemy mines and hidden units (a shimmer only you see). Armies with keen eyes from their research see half as far again. 0: never.", Type.NUMBER, 6, 0, 24, false, 0),
    INFILTRATION("Infiltrators stay hidden", "Units that infiltrate in UA are hidden all the time, for both sides: not drawn, and no enemy can aim at them. They show for three seconds when they use an ability, for a second when they touch an enemy, and while they are inside the sight of an enemy detector (a unit or building with keen sight, or a player: see Seeing mines and hidden units). Off: you vanish only while you crouch or stand still.", Type.TOGGLE, 1, 0, 1, false, 0),
    PROTECT_VILLAGE("Protect the village", "UA's Protect the Civilians, with a village: every army gets a whole village near its first base, with houses, people and its point. An army whose villagers are all dead has lost. Enemy soldiers attack your villagers when they see them. Orks, Daemons and Tyranids cannot trade with their village or harm it; they start with 300 Requisition and 150 Power more instead.", Type.TOGGLE, 0, 0, 1, false, 0),
    MOB_COUNT("Minecraft's mobs", "How many of Minecraft's own monsters, animals and fish appear by themselves.", Type.CHOICE, 0, 0, 1, false, 0, "Normal", "Twice as many"),
    BOSS_KIND("Who the bosses are", "Champions: named heroes and commanders. Monsters: half of them are greater daemons, C'tan and other boss units instead.", Type.CHOICE, 0, 0, 1, false, 0, "Champions", "Monsters too"),
    BOSS_PLACE("Where bosses are", "Anywhere, or at the nearest point nobody holds.", Type.CHOICE, 0, 0, 1, false, 0, "Anywhere", "At free points"),
    AI_SUPERWEAPONS("Enemy armies use superweapons", "A computer army on its last tier builds its race's superweapon building and fires it at your base when it can pay for it. Everybody near the target is warned 30 seconds before it lands.", Type.TOGGLE, 1, 0, 1, false, 1),
    FOOD("Squads need food", "Squads eat out of chests by themselves, but the food has to be with them: a chest within 16 blocks, or the chests of a support vehicle within 48. So a big attack needs supply vehicles. A soldier eats about half a loaf a meal. Hungry squads are a fifth slower and weaker and their courage stays below half; nobody starves. Eldar and Dark Eldar also eat from chests beside any of their gates while they stand near one. Orks, Kroot and Tyranids eat anything, and Tyranids and Kroot also whoever falls near them. Necrons and Daemons never eat. Enemy armies need supplies too: their bases and points feed them, long marches cost double, so take their points. Their ambushes go for your supply vehicles first.", Type.CHOICE, 0, 0, 3, false, 0, "No food", "Every 20 minutes", "Every 10 minutes", "Every 5 minutes"),
    FUEL("Vehicles need fuel", "Vehicles burn coal, charcoal, blaze rods or lava from the same chests: one coal for ten minutes of driving, up to 16 for a titan. Without fuel they crawl. They still shoot.", Type.TOGGLE, 0, 0, 1, false, 0),
    REDSTONE("Redstone feeds generators", "Put redstone in a chest, barrel or hopper beside a generator. One dust keeps it going for a minute, a block for nine. Bonus: it makes twice the Power. Needed: without redstone it makes none.", Type.CHOICE, 1, 0, 2, false, 0, "Off", "Bonus", "Needed"),
    PACE("Pace of the war", "Slows building, research and training for everyone, you and the enemies alike. The enemies think as fast as ever; they just have less to do it with.", Type.CHOICE, 0, 0, 3, false, 0, "Normal", "2x slower", "5x slower", "10x slower"),
    PACE_INCOME("Pace slows income too", "With this on, points, generators, relics and faith pay out slower by the same pace. Off, you save up between orders.", Type.TOGGLE, 1, 0, 1, false, 0),
    SLOW_BUILD("Slower building", "Times the normal building time, for everyone. 10x to 20x suits a long war on a big map.", Type.TIMES, 1, 0.25, 20, false, 1),
    SLOW_RESEARCH("Slower research and training", "Times the normal time for tiers, upgrades and training, for everyone. At 0 research is instant.", Type.TIMES, 1, 0, 20, false, 0),
    SPECIAL("Relics, faith, Ork numbers", "How fast UA's special resources grow. 1 is UA's own number for every second.", Type.TIMES, 1, 0, 20, false, 1),
    RELIC_CAP("Most relics", "Times UA's limit on relics, which starts at 400. From tier 4 on the limit is never lower than your race's dearest unit.", Type.TIMES, 2, 1, 20, false, 1),
    STRIKE_REACH("Deep strike range", "For buildings that can only deep strike nearby in UA (the Daemon Pit, the Sacrificial Circle, the Summoning Core, listening posts). At 3x the Daemon Pit reaches 140 blocks and the Summoning Core 600. The others follow the rule for global powers.", Type.TIMES, 3, 1, 10, false, 3),
    UA_FX("UA effects and sounds", "Abilities, gunfire and deep strikes use UA's own effects and sounds, read from your copy of the game. Off uses Minecraft's particles and sounds.", Type.TOGGLE, 1, 0, 1, false, 1),
    ABILITIES("UA abilities", "Units use the abilities, auras and grenades that UA gives them. Yours are on R, X, C and N; hold Shift for the next four.", Type.TOGGLE, 1, 0, 1, false, 0),
    TRANSPORT_ROOM("Room in transports", "Times the squads UA lets a transport carry. Terminators may use small transports too and take twice the space.", Type.TIMES, 2, 1, 6, false, 1),
    VEHICLE_SPEED("Speed of vehicles", "Times UA's speeds, because Minecraft's land is far bigger than a Dawn of War map. Counts for everything on wheels, tracks and legs that drives by itself.", Type.TIMES, 2, 0.5, 5, false, 1),
    TITAN_HOLD("Titans carry troops and vehicles", "UA gives the Imperator 8 squads and the Manta 20. This gives a few places to the other titans too, and lets all of them take vehicles.", Type.TOGGLE, 1, 0, 1, false, 0),
    TRAMPLE("Superheavies flatten the land", "Titans and relic vehicles crush what is in their way. They never touch Dawn of War buildings.", Type.CHOICE, 2, 0, 3, false, 0, "Off", "Trees and plants", "Trees, hills and rocks", "Everything, your walls too"),
    BLASTS("Size of explosions", "How far the big abilities and superweapons reach. One of UA's metres is one block.", Type.CHOICE, 3, 0, 3, false, 0, "Small: up to 25 blocks", "Minecraft: up to 50 blocks", "Big: up to 100 blocks", "Exactly as in UA"),
    ENEMY_RIDES("Enemy armies ride and cross seas", "Enemy squads travel in transports, fly over oceans once they have aircraft, and use boats before that. Off: they walk everywhere.", Type.TOGGLE, 1, 0, 1, false, 0),
    FIRE_RATE("Guns fire as fast as in UA", "Heavy bolters and other rapid guns spray many small shots, and computer soldiers no longer wait between shots. A second of fire does the same as before. Off: the mod's slower pace.", Type.TOGGLE, 1, 0, 1, false, 0),
    SOLDIER_FEEL("Every soldier plays differently", "Your speed, weight, charge, accuracy on the move, healing and senses follow the soldier you play. His model, weapon, sounds and abilities come from UA in any case. A plain soldier starts as the leader of an honour guard: tougher and harder hitting than his men, and you have to buy a commander like any other unit.", Type.TOGGLE, 1, 0, 1, false, 0),
    SLOW_COOLDOWN("Slower cooldowns", "Times the normal cooldown of abilities and army powers.", Type.TIMES, 1, 0.1, 20, false, 1),
    PRICES("Prices", "Times UA's prices in Requisition and Power, for you. 1 is UA's own numbers.", Type.TIMES, 1, 0.1, 10, false, 1),
    INCOME_KIND("Income numbers", "UA's own: 120 Requisition a minute from a Headquarters, 48 from a point, 60 Power from a generator. Slow: a quarter of that, about what the mod paid before. Automatic: UA's in a Match, slow in Survival.", Type.CHOICE, 0, 0, 2, false, 0, "Automatic", "UA's", "Slow"),
    DECAY("Points and generators run dry", "As in UA: a point or generator pays full for some minutes, then slowly falls to about half. New ones pay full again.", Type.TOGGLE, 1, 0, 1, false, 1),
    INCOME("Your side: income", "Times what your side earns from points, buildings and generators.", Type.TIMES, 1, 0.1, 10, false, 1),
    FREE_REINFORCE("Free reinforcements", "For the rule Automatic reinforcement. Off: every new soldier costs UA's price, and nobody comes when you can't pay. On: they are free.", Type.TOGGLE, 0, 0, 1, false, 0),
    SMALL_SQUADS("Squad size", "Times UA's number of soldiers in a squad. Smaller squads cost less and are lighter for your computer. One soldier is the least.", Type.TIMES, 1, 0.1, 1, false, 1),
    MY_HIT("Your side: damage", "Times the damage your side does. Above 1 the war gets easier. This is on top of UA's numbers.", Type.TIMES, 1, 0.1, 10, false, 1),
    MY_TOUGH("Your side: toughness", "Your side takes this many times less damage.", Type.TIMES, 1, 0.1, 10, false, 1),
    FOE_HIT("Other armies: damage", "Times the damage all other armies do, your allies too.", Type.TIMES, 1, 0.1, 10, false, 1),
    FOE_TOUGH("Other armies: toughness", "All other armies take this many times less damage.", Type.TIMES, 1, 0.1, 10, false, 1),
    START_BONUS("Extra starting Requisition", "Given once, when your Headquarters stands.", Type.NUMBER, 0, 0, 20000, true, 0),
    NEXT_MAN("Fight on as the next man", "On: when you die with a soldier of yours within 48 blocks, you carry on as him. Off: you die. Either way you can take over a soldier of yours: stand in front of him and press O.", Type.TOGGLE, 0, 0, 1, false, 0),
    ONE_LIFE("One life", "If you die, you lose the match.", Type.TOGGLE, 0, 0, 1, false, 0),
    FRIENDLY_FIRE("Friendly fire", "Your shots can hurt your own side.", Type.TOGGLE, 0, 0, 1, false, 0),
    BLAST_BLOCKS("Shells and superweapons dig craters", "Artillery buildings like the Basilisk Magnus and every superweapon blow a hole in the ground where they land. A third: a crater a third as wide as the blast. Whole blast: everything inside it is gone (at most 48 blocks). Bedrock, obsidian and chests stay.", Type.CHOICE, 2, 0, 2, false, 2, "Off", "A third of the blast", "The whole blast"),
    DESTROY_GRENADES("Grenades: how much they break", "Times the normal hole a grenade knocks out of blocks. 0: grenades break nothing. What may break at all is set by Cannons break blocks.", Type.TIMES, 1, 0, 5, false, 1),
    DESTROY_SHELLS("Cannons and artillery: how much they break", "Times the normal hole of tank guns, rockets, turrets and artillery shots. 0: they break nothing.", Type.TIMES, 1, 0, 5, false, 1),
    DESTROY_TITAN("Titan weapons: how much they break", "Times the normal hole of every weapon of a titan or relic vehicle, all its guns and its fists. 0: they break nothing.", Type.TIMES, 2, 0, 8, false, 2),
    DESTROY_SUPER("Superweapons and strikes: how much they break", "Times the crater of superweapons, of the Basilisk Magnus and of orbital strikes. 0: no crater. The shape is set by Shells and superweapons dig craters.", Type.TIMES, 1, 0, 3, false, 1),
    DESTROY_STOMP("Titan feet: how wide they flatten", "Times the width of the path a titan or relic vehicle crushes. 0: it crushes nothing. What it may crush is set by Superheavies flatten the land.", Type.TIMES, 1, 0, 3, false, 1),
    PLAYER_MORALE("Your own morale", "Not in UA. The unit you play loses heart under fire like its squad would: a bar over your hotbar shows it. Broken, you run faster but hit much weaker until it is back over a third. Needs the rule Morale; units that never break in UA never break here.", Type.TOGGLE, 1, 0, 1, false, 0),
    VOID_SHIELDS("Void shields on titans", "As in UA: a titan with Void Shields takes hits on its shield first. Beaten down, the shield stays down for a while; left alone for ten seconds it fills again. The big generators' Titanic Shield Boost makes all your shields whole at once. The shield holds a quarter of the titan's health: that number is not UA's.", Type.TOGGLE, 1, 0, 1, false, 0),
    TRADE_RAID("Trade carriers can be robbed", "Not in UA. With goods travelling by road: a carrier beaten below half its health with an enemy within 8 blocks drops what it carries and drives home alive. Off: only a destroyed carrier loses its goods.", Type.TOGGLE, 1, 0, 1, false, 0),
    FLIGHT_MODEL("Aircraft fly like aircraft", "When you fly one yourself: it cannot stand still in the air, it turns in a curve after your eyes, W is full speed and S is slow. Off: aircraft hover and turn on the spot as before. Skimmers are not changed.", Type.TOGGLE, 1, 0, 1, false, 1),
    WORK_AURAS("Production bonuses quicken workers", "Whatever raises production around itself in UA (the generators' bonus, the Mars Pattern Convoy and the like) also gives your workers near it Haste and Speed. Level 2; for the generators' bonus: your worker upgrade minus one, so nothing at the first upgrade and level 4 at the fifth. UA's own bonus stays.", Type.TOGGLE, 1, 0, 1, false, 1),
    UNIT_LIGHTS("Units and vehicles carry lights", "As in UA: Guardsmen have lights on their guns, bikes and Warhounds have headlights, the Sisters' leaders carry flames, aircraft have wing lights, Necrons and Tau glow. Here the light really falls on the blocks around them, near you, at night and underground. Hidden units carry none.", Type.CHOICE, 1, 0, 2, false, 0, "Off", "Lamps only", "Lamps and glows"),
    DOZER("Dozer blades", "The Leman Russ Demolisher and the Vindicators can lower a dozer blade from their menu. With it down they level everything they drive through, at the height of their tracks: earth, stone, trees, walls. Never bedrock, chests or Dawn of War buildings.", Type.TOGGLE, 1, 0, 1, false, 1),
    STOMP_KILLS("Titan stomp", "A walking titan or relic vehicle deals 55 damage to every foot soldier it steps on, its own side too. Giants on foot, vehicles and buildings are never stomped.", Type.TOGGLE, 1, 0, 1, false, 1),
    WEAPON_FEEL("Shots by weapon family", "Las and gauss beams are very fast, plasma is slow and glows, missiles fly slowly on a trail of smoke, cannon shells are heavy. Off: every shot flies alike.", Type.TOGGLE, 1, 0, 1, false, 1),
    SIEGE("Cannons break blocks", "Tanks, artillery, rockets and grenades knock blocks out of walls. Rifles and bolters don't, as in UA. Everything also means your house.", Type.CHOICE, 1, 0, 2, false, 1, "Off", "Built walls", "Everything"),
    REPAIR("Builders repair", "Your builders patch holes in walls and fix damaged buildings by themselves.", Type.TOGGLE, 1, 0, 1, false, 1),
    FIRE("Flame weapons", "Flamers, burnas, inferno cannons and the like set troops alight, and the ground too. Fires go out after 8 seconds, but wood that caught fire keeps burning.", Type.CHOICE, 2, 0, 2, false, 0, "No fire", "Burn troops", "Burn troops and ground"),
    MELTA("Melta melts blocks", "Meltaguns, multi-meltas, fusion guns and melta bombs slowly melt through blocks: about three shots for a stone. Chests and other containers are safe.", Type.CHOICE, 2, 0, 2, false, 0, "Off", "Built walls", "Everything"),
    PLAN_COST("Blueprint materials", "What builders need for your blueprints. Real blocks come from your base's store, chests by the site, or your own pockets when you are near.", Type.CHOICE, 0, 0, 1, false, 0, "Real blocks", "Free"),
    PLAN_SPEED("Blueprint speed", "How fast builders work on blueprints and zones. Normal is about one block a second for each builder.", Type.TIMES, 1, 0.1, 20, false, 1),
    OUTPOSTS("Enemy outposts", "Points enemies hold get a listening post, a garrison and, in higher tiers, turrets. They pay for all of it.", Type.TOGGLE, 1, 0, 1, false, 0),
    FOLK("Every race uses villagers its own way", "What you can start at a village's bell depends on your race: Chaos converts, Dark Eldar farm souls, Tau arm them, and so on. Enemy armies do it too.", Type.TOGGLE, 1, 0, 1, false, 0),
    FOLK_PACE("Pace of village work", "How quickly villages are used up or put to work. 1 takes one villager every few minutes; lower is slower.", Type.TIMES, 1, 0.1, 5, false, 1),
    BIG_VILLAGES("Bigger villages", "Villages have more streets and houses and lie a little further apart. Counts for worlds you make from now on; a world keeps what it started with.", Type.TOGGLE, 1, 0, 1, false, 0),
    ENEMY_GROUND("Enemy land changes", "Only for the look, so you can see whose land you walk on. Up to 64 blocks around an enemy base, grass, dirt and sand really turn into other blocks, a few every second: netherrack and crimson nylium for Chaos, mud and coarse dirt for Orks, deepslate and tuff for Necrons, moss and calcite for Eldar, and so on. You can dig them up. It changes no fighting and no income, and never touches anything built. The blocks stay when the base falls.", Type.TOGGLE, 1, 0, 1, false, 0),
    LIVING_BASES("Living enemy bases", "This many of the nearest enemy bases keep running for real while nobody is there. The others are worked out in numbers. Each one costs speed.", Type.NUMBER, 2, 0, 8, false, 0),
    ENEMY_WALLS("Enemy walls", "Enemy builders put up walls, towers and gates around their bases.", Type.TOGGLE, 1, 0, 1, false, 0),
    CREEPER_BLAST("Creepers against buildings", "A creeper that blows up takes this share of the full health, in percent, from every building in its blast. 0: only Minecraft's own small damage.", Type.NUMBER, 50, 0, 100, false, 0),
    KEEP_ITEMS("What you keep when you die", "Weapons and codex: everything else lies where you fell. Everything: nothing drops. Nothing: all of it drops, and you get your soldier's weapons anew.", Type.CHOICE, 0, 0, 2, false, 1, "Weapons and codex", "Everything", "Nothing"),
    BORDER("World border", "An invisible wall around the war, for a short match: nobody can walk off or get lost, and the world stays small on your disk. It lies about half again as far out as the enemy bases. Leave it off if you want to explore, reach far villages and rare places, or let enemies found bases far away.", Type.TOGGLE, 0, 0, 1, true, 0);

    /** The order and headings people see them in. */
    public static final java.util.Map<String, List<WorldOption>> GROUPS = new java.util.LinkedHashMap<>();
    static {
        GROUPS.put("The map", List.of(PROTECT_VILLAGE, MOB_COUNT, DISTANCE, RANDOM_DISTANCE, POINT_SPREAD, POINT_DENSITY, RARE_RELICS, RARE_GIFTS, WEATHER, END_CRITICAL, OUTER_POINTS, BIG_VILLAGES, BORDER));
        GROUPS.put("Enemy armies", List.of(AI_SUPERWEAPONS, ENEMY_AI, WITS, UA_TACTICS, RACE_WAYS, COMMANDERS, BODIES, CHARACTER, MODEL, TALK, TAUNTS, NEWS, ENEMY_HP, PEACE, UNITED, SIDES, EXTRA_ARMIES, FRIENDS, ALLIES, ENEMY_BASES, ENEMY_GROWTH, ENEMY_BUILDINGS, OUTPOSTS, ENEMY_WALLS, ENEMY_RIDES, ENEMY_GROUND, LIVING_BASES));
        GROUPS.put("Survival: food, blocks, fuel", List.of(WORK_AURAS, BLOCK_COST, BLOCK_SCALE, WORKER_STEPS, WORKERS_PER_HQ, HQ_RISE, CAPTURERS, BUILDER_LEADERS, BIOMASS, WORKER_FEATS, XP_BANK, SOUL_POWERS, DAEMON_ECONOMY, POTIONS, POTION_DROPPER, BIOME_GATHER, MINING, FOOD, FUEL, TRADE_ROUTES, TRADE_RAID, MC_SKILLS, PORTAL_FOLLOW, PORTAL_TANKS, REDSTONE, PLAN_COST, PLAN_SPEED, REPAIR));
        GROUPS.put("Pace and income", List.of(PACE, PACE_INCOME, SCRIPT_TIME, SLOW_BUILD, SLOW_RESEARCH, TRAIN_TIME, SLOW_COOLDOWN, INCOME, AI_INCOME, INCOME_KIND, PRICES, DECAY, SPECIAL, RELIC_CAP, START_BONUS, ZONE_SIZE, ARMY_CAP, MY_CAP, FOE_CAP));
        GROUPS.put("Destruction", List.of(SIEGE, DESTROY_GRENADES, DESTROY_SHELLS, DESTROY_TITAN, BLAST_BLOCKS, DESTROY_SUPER, TRAMPLE, DESTROY_STOMP, STOMP_KILLS, DOZER, MELTA, FIRE));
        GROUPS.put("Battle", List.of(INFILTRATION, CORPSES, TITAN_GUNS, BOSS_COUNT, BOSS_KIND, BOSS_PLACE, BOSS_PRIZE, DETECT, UA_STATS, BATTLE_LENGTH, ARTILLERY, MORALE, ABILITIES, UA_FX, VOICES, TRAITS, GARRISON, LEADERS, GLOBAL_REACH, STRIKE_REACH, BLASTS, CREEPER_BLAST, FRIENDLY_FIRE, FIRE_RATE, WEAPON_FEEL, SOLDIER_FEEL, FREE_REINFORCE, SMALL_SQUADS, MY_HIT, MY_TOUGH, FOE_HIT, FOE_TOUGH, KEEP_ITEMS, NEXT_MAN, ONE_LIFE));
        GROUPS.put("Vehicles and titans", List.of(VOID_SHIELDS, VEHICLE_SPEED, TRANSPORT_ROOM, TITAN_HOLD, TRAMPLE, FLIGHT_MODEL, UNIT_LIGHTS));
        GROUPS.put("Villages, Nether, End", List.of(FOLK, FOLK_PACE, GOLEMS, NETHER_KEEPS, NETHER_GIFT, CHAOS_NETHER, DAEMONS, END_LORD, WILD));
        GROUPS.put("Raids and bases by the clock", List.of(EXPANSION, RAID_SPEED, RAID_SIZE, RAID_TARGET, RAID_GROWTH, RAID_NIGHT, RAID_SURVIVAL, INVASION_DAY, SETTLEMENTS));
    }

    public enum Type { LOG, NUMBER, TIMES, CHOICE, TOGGLE }

    public final String title, text;
    public final Type type;
    public final double normal, min, max, old;
    /** Only matters when a world is made. */
    public final boolean newOnly;
    public final List<String> choices;

    /** old = the value that behaves like the mod without us, used for worlds made before this add-on. */
    WorldOption(String title, String text, Type type, double normal, double min, double max, boolean newOnly, double old, String... choices) {
        this.title = title;
        this.text = text;
        this.type = type;
        this.normal = normal;
        this.min = min;
        this.max = max;
        this.newOnly = newOnly;
        this.old = old;
        this.choices = List.of(choices);
    }

    public double clamp(double v) {
        double c = Math.max(min, Math.min(max, v));
        return type == Type.TIMES ? Math.round(c * 100) / 100.0 : Math.round(c);
    }

    /** Values that can make a big war stutter. */
    public boolean heavy(double v) {
        return switch (this) {
            case MY_CAP -> v > 3;
            case FOE_CAP -> v > 2;
            case AI_INCOME, EXTRA_ARMIES -> v >= 5;
            case ENEMY_BUILDINGS -> v > 20;
            case LIVING_BASES, BODIES -> v > 4;
            default -> false;
        };
    }

    public String show(double v) { return say(v) + (heavy(v) ? " - can lag" : ""); }

    private String say(double v) {
        return switch (type) {
            case LOG -> String.format("%,d blocks", Math.round(v));
            case NUMBER -> String.format("%,d", Math.round(v));
            case TIMES -> (v == Math.rint(v) ? String.valueOf((int) v) : String.valueOf(Math.round(v * 100) / 100.0)) + "x";
            case CHOICE -> choices.get((int) Math.max(0, Math.min(choices.size() - 1, v)));
            case TOGGLE -> v > 0 ? "On" : "Off";
        };
    }
}
