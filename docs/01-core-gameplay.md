# The King in Yellow - Core Gameplay
**Use of AI Declaration:** AI was **not used** to create the original requirements and story treatment. AI was used to document the playable build.

## Playable build

The standard run visits five map entries. See the [player guide](../README.md#play) for controls and the [algorithm guide](03-data-structures-and-algorithms.md) for code and test references.

| Map | What the player does |
| --- | --- |
| Village | Start as Raven, speak to Dove, and enter the Gloomy Forest through the Village door. |
| Tree maze | Compare a target with the signs at each fork in a generated AVL tree. Correct first choices earn XP, and wrong branches contain skeletons. |
| Pacman | Recover five Emerald Keys while avoiding XP-draining orbs and skeletons. An optional Route Guide weighs enemy exposure, XP, and walking distance. |
| Memoization | Reuse earlier door passwords and solve the final sum. Pen and Paper and the Calculator are optional shop tools. |
| Boss arena | Fight Dove and her skeleton waves with the Guard Sword, potions, and the Necklace's temporary defense. Defeating Dove wins the run. |

Save and load are available through five local slots. The course brief and original story treatment below record the design targets for the project.

##  Deliverables Overview
The project's goal is to make a role-playing game that satisfies the requirements, restrictions, and criteria set by the course instructor.

### Project Requirements
Create an interactive adventure game that demonstrates multiple Data Structures and Algorithms concepts.
The system shall do the following:
- Generate dungeon maps
- Manage Inventory
- Compute shortest paths
- Prioritize enemies
- Support save/load mechanics

### Project Deadline and Events
- Deadline: December 9, 2026
- Presentation and Defense: December 15, 2026

### Criteria
| Criteria | Percentage |
| -------- | ------------ |
| Problem Analysis & Design | 15 |
| Functionality & Completeness | 25 |
| Application of DSA concepts | 25 |
| Code Quality & Documentation | 15 |
| Presentation & Defense | 20 |
| Total | 100 |

## Project Details
###  Scope and Limitations
- [Game] Text based or GUI game
- [Game] 5-10 dungeon maps
- [Game] Inventory System
- [Game] Enemy encounters
- [Game] Every dungeon/map should be good for 2-3 minutes when played normally
- [Game] The character skills should be 1 basic attack + 2 special attacks.
- [Game] No multiplayer
- [Game] No networking
- [Game] No online services
- [Game] Single-player only
   - Any defensive skills will be added if time permits.
- [Storyline] Should be 10-15 minutes when speedran
- [Storyline] A boss fight at the end, with all the concepts from previous levels
- [Assets] Pixel art 16x16 with 8bit color palette
- [Assets] It will follow the 80s - 90s aesthetic or retro

### Storyline

In the vast universe of cosmos, there's a remote village called Stirling. People in the village lived a pretty peaceful life. One day, a villager discovers the legend of the King in Yellow. It was in the scriptures of Dsaa that when the village has successfully summoned the King in Yellow, they could wish for anything they could ask for, whether money or power, nothing will stop you and the King will grant it. As soon as the village knew that fact, they all started to find a way to summon this powerful King in Yellow, even going to the point of worshipping the King. 

In the same old village lived a boy named Raven, he lived yet a simple life. Compared to everyone in the village, he's not obsessed with this summoning mission for the King in Yellow. He finds it rather useless as there's no proof that the King in Yellow does exist, but he does go in various summoning circles that he's invited to. On his coming of age, his late grandfather gave him a necklace. His grandfather tells him to take good care of this necklace, as this necklace is his key of success in life. Raven did not believe his grandfather, but he did took good care of the necklace. It was shiny, and it almost seems like it has no colors.

3 years later, the boy was wondering around the citadel when he bumped into this ominous lookng necromancer named Aurienne, who told him the truth about the King in Yellow: turns out, the scriptures of Dsaa left out a lot of details about the King. It is true that when you summon the King in Yellow, the King will grant you anything you'd wish for, but you have to sacrifice something great for the King to give you what you want. That or the Viscara Fruit, this fruit is said to be so great that the King will never ask for anything after it ate the fruit.

Only that the Viscara fruit is buried deep into the forest of Elderwood and in the Glasfryn dungeon. This could mean that throughout your journey to find this fruit, you might face your death before you could even touch it.

And so, Raven and Aurienne ventured into the journey of finding the Viscara fruit. On their way, Aurienne shared many stories and secrets with Raven. The man is in awe with how much experience Aurienne seems to have. Along their journey, they promised that they won't leave each other.

Althroughout their journey, the two faced many enemies and brain-melting puzzles. Upon reaching the place where the Viscara fruit is, the two of them we trapped into the lair of the King in Yellow who revealed the truth, Aurienne is working for the King, and now the King shall defeat Raven.

Aurienne started to attack Raven, with him dodging her attack, he asks Aurienne why she did this. She revealed that the necklace he has is the last gemstone that the King needs to become powerful. There was never a viscara fruit, she just lured Raven into the lair so that the King could grant her wishes.

Raven was able to defeat Aurienne, but not the King in Yellow. In the end, the King in Yellow obtains the amethyst on his necklace and places it on the last hole on his crown. The crown gravitates towards the King and lands on its head. The King ascends to a different color; yellow, white, then blue. The most powerful color. Now, the King in Yellow is as big as the cosmos. With a snap, the King destroys all of cosmos.

And thus completing the cycle: in nothingness, there is something, that something turns everything into nothing.

### Story Specifications
- At any point in the story shall not mention the King as a person.
- The cycle is static, the Scriptures of Dsaa has it inscribed all along. The King was never supposed to be defeated
- Aurienne is **not** an ally
- Aurienne shall not appear as a character while Raven is venturing. She can only show as a dialog or subtitle.
- Aurienne will only appear on the 1v1 battle.
- Aurienne can summon dead enemies that they have fought.
- The King in Yellow has all the skills that the enemies they fought have.
