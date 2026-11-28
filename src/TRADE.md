# How goods change hands in Pulchra

Two separate systems move goods:

- **The local market** ([Market.java](Market.java)) runs inside every settlement every week, and its prices move.
- **Long-distance trade** ([Trade.java](Trade.java)) only starts when a settlement posts an order because it's running short. It uses the fixed values in `Trade.VALUE`, such as stone 1.5 bread, tools 6 and lumber 0.3.

The two systems don't share prices yet.

## Settlements

A settlement ([Settlement.java](Settlement.java)) is a group of settled tiles that touch side to side. Corners don't count. `TileManager.regroup()` finds them at the start and end of every week, and whenever a tile is settled.

| Kept by each tile | Shared by the whole settlement |
|---|---|
| Terrain, fields, natural logs and stone, game | One stockpile: every tile uses the same store |
| Infrastructure level, ring rule, upkeep | One market: prices, job groups, the village purse |
| Population cap and residents | One food plan: tiles only retrain when the whole settlement is short |
| Building projects, training | Meals: everyone eats from the shared stores |

```mermaid
flowchart TD
  A["A tile is settled: founded, or people move in over a cap"] --> B{"Touches a settlement on a side?"}
  B -- "No" --> NEW["A new settlement with a new name"]
  B -- "One" --> JOIN["It joins, bringing its goods into the shared store"]
  B -- "Two or more" --> MERGE["They merge: the one with more people keeps its name, seat and prices"]
  C["A tile dies out"] --> D{"Does that cut the settlement in two?"}
  D -- "No" --> LEAVE["The tile leaves with nothing"]
  D -- "Yes" --> SPLIT["The part with the seat keeps it, the other part gets a new name and its people's share of the stores"]
```

The seat is where the settlement started, or its most built-up tile. Trade orders are addressed to the seat, and the map shows the settlement's name there.

### States

A state ([State.java](State.java)) is a political entity that rules settlements. `TileManager.assignStates()` keeps them up to date after every regroup:

- Each starting settlement founds a kingdom ("Kingdom of Halfield") and is its capital.
- A settlement founded by an expedition joins the state of the settlement the expedition set out from. Old saves are sorted out the same way when they load.
- When settlements of different states grow together, the one with more people keeps its state.
- A state with no settlements left falls. One that loses its capital is ruled from its biggest settlement.
- A state rules the land within 2 tiles of every tile of its settlements: the 5×5 square around each one (`TileManager.TERRITORY_RADIUS`, not the sea). Where two states reach the same tile, it goes to the one whose nearest settled tile is closer, counting square steps first and then straight-line distance. A tile exactly halfway belongs to neither, and that's where the border runs.

States don't trade or set policy yet: each settlement still governs itself.

## The order of one week

`TileManager.update()` runs these steps in order. Step 2 runs once per settlement, for all its tiles together, and the local market is step 2c. Long-distance orders are posted in steps 3, 4 and 7 and filled in step 9.

```mermaid
flowchart TD
  G["0. Regroup: settled tiles that touch become one settlement"] --> H
  H["1. Hunt: hunters' meat is theirs"] --> TILE
  subgraph TILE ["2. Each settlement, TileManager.updateSettlement"]
    direction TB
    R["a. Food plan for the whole settlement, then job changes on each tile"] --> HV["b. Each tile harvests: harvesters own what they gather"]
    HV --> MK["c. Local market, once for the settlement: sell, buy, prices move"]
    MK --> CR["d. Each tile crafts: orders first, then each maker's best recipe"]
    CR --> EAT["e. Meals from the shared stores: own food first, then help from others"]
    EAT --> POP["f. Births and deaths on each tile, then spoilage once"]
  end
  TILE --> UP["3. Upkeep on each tile: pay materials and labor, post an order if short"]
  UP --> SF["4. Food: a settlement under 4 weeks posts a bread order"]
  SF --> OV["5. Overflow: people over the cap move to a neighbour"]
  OV --> BU["6. Start building a level if ready"]
  BU --> PR["7. Projects plan: production orders, training, buy orders"]
  PR --> UC["8. Order upkeep goods that must be made, such as tools and bricks"]
  UC --> TS["9. Trade step: fill orders from sellers within 15 tiles"]
  TS --> CO["10. Commission a partner or send an expedition if unmet for 8 weeks"]
  CO --> EXP["11. Expeditions travel and found settlements"]
  EXP --> RG["12. Regroup again"]
  classDef local fill:#e6f1f1,stroke:#0b5d63,color:#14161a
  classDef far fill:#fbf0df,stroke:#9a5b00,color:#14161a
  class MK local
  class UP,SF,PR,TS,CO far
```

## Where goods and bread go inside a settlement

Each job group owns what it makes and keeps a purse of bread. A group is everyone in that job across all the settlement's tiles, so the farmers on a farm tile sell to the millers in the town. The village owns everything no group does. Arrows show goods moving and who pays.

```mermaid
flowchart LR
  LAND(["The land"])
  F["Farmers"]
  MI["Millers"]
  LJ["Lumberjacks and miners"]
  WC["Woodcrafters and masons"]
  HH["Households, everyone"]
  V[("Village purse and stock")]
  HG["Hungry groups"]

  LAND -- "wheat" --> F
  LAND -- "logs, stone" --> LJ
  F -- "wheat" --> MI
  MI -- "bread as payment" --> F
  MI -- "bakes bread: new money" --> MI
  LJ -- "logs, stone" --> WC
  WC -- "bread as payment" --> LJ
  WC -- "lumber, tools" --> HH
  HH -- "bread as payment" --> WC
  WC -- "tools, bricks for upkeep" --> V
  V -- "bread as payment" --> WC
  V -- "spare stock beyond its reserve" --> WC
  F -- "5 percent of every sale" --> V
  WC -- "5 percent of every sale" --> V
  F -- "spare food as help" --> HG
  V -- "food as help" --> HG
```

## Local market: one good, one week

The market runs for each good in turn: meat, then wheat, then everything else. Buyers spend as they go, so earlier goods get first call on the bread.

```mermaid
flowchart TD
  A["Good on the market this week"] --> S{"Who has spare?"}
  S -- "Group holds more than it keeps" --> S1["Group offers it"]
  S -- "Village holds more than its upkeep reserve" --> S2["Village offers it"]
  S1 --> H{"Price below 3/4 of normal value?"}
  S2 --> H
  H -- "No" --> SUP["Full offer"]
  H -- "Yes, and it keeps" --> SUP2["Holds some back, none below 1/4"]
  H -- "Wheat or meat" --> SUP
  A --> B{"Who wants it?"}
  B -- "Maker's best recipe uses it" --> M{"Price at or below what it adds to the product?"}
  M -- "Yes" --> BM["Bids a week's use, up to 2x if cheap and it keeps"]
  M -- "No" --> X["No bid"]
  B -- "Households: lumber, tools" --> BH["Bids a year's use over 52, more when cheap"]
  B -- "Non-hunters: meat" --> BF["Bids 30 percent of their food"]
  B -- "Village below its reserve" --> BV["Bids the shortfall"]
  BM --> C["Each bid capped by the bread they can spend, makers may borrow"]
  BH --> C
  BF --> C
  BV --> C
  SUP --> T["Sold = smaller of offered and wanted, shared in proportion"]
  SUP2 --> T
  C --> T
  T --> P["Seller paid in bread, less 5 percent to the village"]
  T --> Q{"Wanted more than offered?"}
  Q -- "Yes" --> U["Price rises next week"]
  Q -- "No" --> D["Price falls next week"]
```

Each week a price moves by a factor of `exp(0.3 × (wanted − offered) / (wanted + offered))`. It stays between 0.02× and 50× its value in `Trade.VALUE`. Materials for food are capped lower: wheat never costs more than 90% of the bread it makes, so millers always keep a share and never stop buying. A week without milling can starve a settlement whose stores are empty.

## How a maker chooses what to make

```mermaid
flowchart TD
  W["A maker group starts the week"] --> O{"Any production orders from a project?"}
  O -- "Yes" --> OR["Make them from the village's stock, the village pays for the work"]
  OR --> L{"Time left?"}
  O -- "No" --> L
  L -- "No" --> DONE["Done"]
  L -- "Yes" --> E["For each of its recipes"]
  E --> E1{"Materials in the tile?"}
  E1 -- "No" --> SKIP["Skip this recipe"]
  E1 -- "Yes" --> E2{"Village already has 500 spare of the product?"}
  E2 -- "Yes, and it is not food" --> SKIP
  E2 -- "No" --> E3["Earnings a week = (price minus materials) x rate"]
  E3 --> BEST["Pick the best, food always wins"]
  BEST --> MAKE["Make it from its own materials, topped up from the village's spare"]
  MAKE --> OWN["The product is the group's to sell"]
```

## A maker on credit

Makers can buy materials before they have bread, owing up to 4 weeks of what they make. The debt is a negative bread purse, and the village is the lender.

```mermaid
sequenceDiagram
  participant LJ as Lumberjacks
  participant WC as Woodcrafters
  participant V as Village
  participant HH as Households
  Note over WC: Week 1, purse at 0 bread
  LJ->>WC: 30 logs
  WC->>LJ: 45 bread, borrowed
  Note over WC: Purse at -45, credit limit is 4 weeks of output
  WC->>WC: Makes 450 lumber
  Note over WC: Week 2
  HH->>WC: Buy lumber, pay bread
  V->>WC: Buys lumber for upkeep, pays bread
  Note over WC: Purse back above 0, debt repaid
```

## Long distance: an order's life

A settlement buys and sells as one. An order posted by any of its tiles goes to its seat, and what arrives lands in its shared store.

```mermaid
flowchart TD
  T{"Why post an order?"} -- "Upkeep owed, or under half a year in stock" --> O["Order posted"]
  T -- "Project can't gather, harvest or make it" --> O
  T -- "Food under 4 weeks" --> O
  O --> F["Look at other settlements' seats within 15 tiles, nearest first"]
  F --> SP{"Seller has surplus?"}
  SP -- "Yes: stock minus a year of upkeep for all its tiles, project needs and 6 weeks of food, never meat, never what it is buying" --> SELL["Sells what the buyer can pay for"]
  SP -- "Nobody does" --> UN["Unmet week counted"]
  SELL --> PAY{"What is bought?"}
  PAY -- "Goods" --> PF["Buyer pays in bread or wheat, keeping 3 weeks of bread"]
  PAY -- "Food" --> PG["Buyer pays in its most plentiful spare goods"]
  PF --> SH["Both loads go by road: the safest path on land, quicker where it is worn"]
  PG --> SH
  UN --> W{"8 weeks unmet, and nobody nearby produces it?"}
  W -- "Stone, logs or metal" --> CM["Nearest partner on suitable land trains 2 harvesters for trade"]
  CM -- "No partner can" --> EX["Expedition to found a mine or camp: 40 adults, well fed, auto-expeditions on"]
  EX -- "No such land within reach" --> HP["Logged as hopeless, retried after 5 years"]
```

## A long-distance order over time

An example: a hamlet 10 tiles from a quarry runs short of stone for upkeep.

```mermaid
sequenceDiagram
  participant B as Hamlet
  participant T as Trade planner
  participant S as Quarry 10 tiles away
  B->>T: Week 1, upkeep short, order 40 stone
  T->>S: Nearest seller within 15 tiles with surplus?
  S-->>T: 3,000 stone spare
  T->>S: Take 40 stone from its stock
  T->>B: Take 60 bread from its stock, at the fixed value of 1.5 each
  Note over B,S: Both loads on carts along the road, about 2 weeks for 10 tiles of unworn grassland
  T->>B: Week 3, 40 stone arrive in the village stock
  T->>S: Week 3, 60 bread arrive in the village stock
  Note over B: Upkeep is paid next week
```

## Food when a settlement runs short

```mermaid
flowchart TD
  P["Each week, before the harvest"] --> P1{"Does the whole settlement make what it eats, plus 10 percent?"}
  P1 -- "Yes" --> OK0["No tile retrains for food"]
  P1 -- "No" --> P2["The shortfall is shared among tiles that make less than they eat"]
  P2 --> P3["Idle workers become laborers, then enough service workers to cover it, keeping one of each job"]
  P3 --> P4["Laborers and others retrain as farmers, millers or hunters"]
  A["The settlement's food"] --> B{"Under 4 weeks of eating?"}
  B -- "No" --> OK["Nothing happens"]
  B -- "Yes" --> E["Order bread up to 6 weeks from other settlements within 15 tiles"]
  E --> G["Pay in its most plentiful spare goods"]
  A --> IN["At mealtime, from the shared stores"]
  IN --> IN1["Each group eats its own food, meat first"]
  IN1 --> IN2{"Anyone short?"}
  IN2 -- "No" --> OK
  IN2 -- "Yes" --> IN3["Groups with over 2 weeks of food help, then the village's stock, then anyone's"]
  IN3 --> IN4["Help recorded per job, starving only if the whole settlement is out"]
```

## Who buys and sells, and the limits

| Who | System | Sells when | Buys when | Limit |
|---|---|---|---|---|
| Harvesters | Local | Every week: all their harvest beyond any recipe needs. Farmers always sell wheat, even when it's cheap. | Meat (30% of their food) and household goods | Spend only bread beyond 2 weeks of food |
| Makers | Local | What they made, beyond a week of their own materials | Materials for whichever recipe earns most a week. They skip it if the village already has 500 spare, or the materials aren't in the tile. | Won't pay more than a material adds; credit up to 4 weeks of output |
| Millers | Local | Bread is money, so it's never "sold" | Wheat, always (they always bake) | Wheat price can't go above the bread it makes |
| Households | Local | – | 2 lumber and 0.1 tools per person a year, used up | Up to 2× as much when cheap; less when dear |
| Village purse | Local | Its stock beyond 2 years of upkeep and its next level (never food) | Up to that same reserve | Spends 10% of its purse a week; earns 5% of every sale |
| Village | Long distance | Surplus beyond a year of upkeep, project needs and 6 weeks of food | Upkeep, project and food shortfalls | Within 15 tiles, fixed values, paid in bread or spare goods |

## Scenarios, step by step

### Farmers sell wheat to millers (local)
1. 64 farmers harvest, and the wheat is theirs.
2. Millers bid for a week's milling, and more if wheat is cheap.
3. Wheat sells at about 0.8–0.95 bread, and the farmers are paid less 5%.
4. Millers bake. The bread is theirs, and it is money.
5. If there's more wheat than the millers can mill, the price slides toward 0.02. That is the "too few millers" signal.

### Woodcrafters pick tools or lumber (local)
1. At normal values, tools earn (6 − 2.1) × 260 a year, against lumber's (0.3 − 0.1) × 1,500.
2. So they make tools, buying lumber and stone.
3. Once 500 tools are spare, or the price drops, they switch back to lumber.

### The village buys bricks for upkeep (local)
1. Level 4 keeps 2 years of upkeep plus level 5's materials, so it wants 2,300 bricks.
2. It bids for the shortfall, spending up to 10% of its purse a week.
3. Masons who hold stone answer. With no masons in the tile, the price climbs to its ceiling of 50.

### A hamlet short of stone (long distance)
1. Upkeep can't be paid and the land has no stone left, so the hamlet posts an order.
2. The nearest settlement within 15 tiles with surplus stone sells.
3. The hamlet pays in bread or wheat. Both loads go along the road between them and arrive when the trip is done (see Roads).
4. The stone lands in the village's stock, not any group's.

### Nobody sells stone (long distance)
1. Orders go unmet for 8 weeks, and nobody in range has miners.
2. The nearest partner on hills trains 2 miners as a trade job.
3. If no partner can, a large, well-fed village sends an expedition to found a quarry.

## Roads

Carts follow roads. Each route takes the safest path on land between the two settlements: the one expeditions take (`TileManager.findSafestPath`), weighing each tile's crossing time against its danger and never crossing the sea. If there's no way by land, carts go straight.

```mermaid
flowchart LR
  S["A sale between two settlements"] --> P["Path: safest way on land, worked out again every 4 weeks"]
  P --> T["Trip: add up the minutes to cross each tile, at a cart's pace of 5 unworn grassland tiles a week, at least 1 week"]
  P --> W["Wear: each load adds 1 road use per 10 bread of value to every tile on its path"]
  W --> R["Worn tiles are quicker to cross (up to about twice as fast) and safer"]
  R --> P
  R --> E["Expeditions' paths get quicker and safer too"]
```

Road wear fades to 80% each year unless it's used. The GUI's **Roads** view shades land darker brown the more it's been travelled. Clicking a tile shows its road use, how long it takes to cross now compared with unworn, its danger, and the trade routes through it. Routes and carts on the Trade map follow their paths.

A trip is counted in whole weeks with at least 1, so roads shorten long routes in weeks but mostly make short ones safer.

## The Trade map

The GUI's **Trade** view shows trade at three levels:

- **Tiles:** settled tiles are green if their land grows more food (wheat and meat) than their people eat, and orange if they're fed by the rest of their settlement. The stronger the colour, the bigger the gap. Inside a settlement the stores are shared, so this is how food moves between its tiles. Each tile keeps running averages of what it grows and eats (`Tile.getFoodGrown`, `getFoodEaten`).
- **Settlements:** a line for each long-distance trade route used in the last 52 weeks, with an arrow toward the buyer and thickness by value. Yellow dots are carts on the road, partway along by how far they've come. Sales are kept in `Trade.getHistory()`.
- **States:** routes are blue within a state, red between states and grey when an independent settlement is involved. State borders are dashed.

Clicking a settlement shows its tile's food, which of its tiles feed the others, its market's turnover, what it sold to and bought from each partner over the last year, carts on the road, and trade within and between states.

## Where the two systems don't fit yet

- Long-distance trade ignores market prices. Stone selling for 75 locally still ships at 1.5.
- Long-distance sellers take from the village's stock first, then from the groups. The village purse pays the groups at market price when it can.
- Goods and payments that arrive go to the village, not to whoever ordered or sold them.
- There's no direct trade within 5 km between settlements yet: each settlement is its own market. Direct trade within 5 km is a later step, and merchants will replace long-distance trade after that.

## Key numbers

| Constant | Value | Where |
|---|---|---|
| Market tax to the village | 5% | `Market.MARKET_TAX` |
| Price speed | 0.3 | `Market.PRICE_SPEED` |
| Price range | 0.02× – 50× `Trade.VALUE` | `Market.MIN_PRICE_FACTOR`, `MAX_PRICE_FACTOR` |
| Food a group keeps before spending | 2 weeks | `Market.FOOD_RESERVE_WEEKS` |
| Village spending | 10% of its purse a week | `Market.VILLAGE_SPEND_PER_WEEK` |
| Makers' credit | 4 weeks of output | `Market.CREDIT_WEEKS` |
| Extra buying when cheap | up to 2× | `Market.MAX_CHEAP_BUYING` |
| Sellers hold back below / sell all above | 25% / 75% of value | `Market.HOLD_BELOW`, `SELL_ALL_ABOVE` |
| Share of food bought as meat | 30% | `Market.MEAT_SHARE` |
| Household use a year, per person | 2 lumber, 0.1 tools | `Market.HOUSEHOLD_PER_YEAR` |
| Spare stock that stops makers | 500 | `Tile.DEFAULT_STOCK` |
| Long-distance trade range | 15 tiles | `Trade.TRADE_RANGE` |
| Cart pace | 5 tiles a week on unworn grassland | `Trade.CART_MINUTES_PER_WEEK` (from `TRAVEL_TILES_PER_WEEK`) |
| Road wear from a load | 1 per 10 bread of value, on every tile of its path | `Trade.BREAD_PER_ROAD_USE` |
| Road wear left after a year | 80% | `Tile.road_decay_per_year` |
| Weeks before a route's path is worked out again | 4 | `Trade.ROUTE_REFRESH_WEEKS` |
| Food a seller keeps | 6 weeks | `Trade.FOOD_KEEP_WEEKS` |
| Bread a buyer keeps when paying | 3 weeks | `Trade.FOOD_SPEND_KEEP_WEEKS` |
| Food that triggers a bread order | under 4 weeks | `TileManager.SHARE_WANT_WEEKS` |
| Most a food material costs | 90% of the food it makes | `Market.FOOD_INPUT_SHARE` |
| Bread one freed service worker is counted on for | 15 a week | `Tile.FOOD_PER_FREED_WORKER` |
| Unmet weeks before commissioning or an expedition | 8 | `TileManager.RESOURCE_SEARCH_WEEKS` |
| Adults needed to send an expedition | 40 | `TileManager.MIN_ADULTS_FOR_COLONY` |
| Years before retrying an expedition | 5 | `TileManager.COLONY_RETRY_YEARS` |
