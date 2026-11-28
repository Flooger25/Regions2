# How goods change hands in Pulchra

Two separate systems move goods:

- **The local market** ([Market.java](Market.java)) runs inside every settled tile every week, and its prices move.
- **Long-distance trade** ([Trade.java](Trade.java)) only starts when a village posts an order because it's running short. It uses the fixed values in `Trade.VALUE`, such as stone 1.5 bread, tools 6 and lumber 0.3.

The two systems don't share prices yet.

## The order of one week

`TileManager.update()` runs these steps in order. The local market is step 2c. Long-distance orders are posted in steps 3, 4 and 7 and filled in step 9.

```mermaid
flowchart TD
  H["1. Hunt: hunters' meat is theirs"] --> TILE
  subgraph TILE ["2. Each tile, Tile.update"]
    direction TB
    R["a. Job changes for food"] --> HV["b. Harvest: harvesters own what they gather"]
    HV --> MK["c. Local market: sell, buy, prices move"]
    MK --> CR["d. Crafting: orders first, then each maker's best recipe"]
    CR --> EAT["e. Eating: own food first, then help from others"]
    EAT --> POP["f. Births, deaths, spoilage"]
  end
  TILE --> UP["3. Upkeep: pay materials and labor, post an order if short"]
  UP --> SF["4. Food: neighbours share bread, post a bread order if under 4 weeks"]
  SF --> OV["5. Overflow: people over the cap move to a neighbour"]
  OV --> BU["6. Start building a level if ready"]
  BU --> PR["7. Projects plan: production orders, training, buy orders"]
  PR --> UC["8. Order upkeep goods that must be made, such as tools and bricks"]
  UC --> TS["9. Trade step: fill orders from sellers within 15 tiles"]
  TS --> CO["10. Commission a partner or send an expedition if unmet for 8 weeks"]
  CO --> EXP["11. Expeditions travel and found settlements"]
  classDef local fill:#e6f1f1,stroke:#0b5d63,color:#14161a
  classDef far fill:#fbf0df,stroke:#9a5b00,color:#14161a
  class MK local
  class UP,SF,PR,TS,CO far
```

## Where goods and bread go inside a tile

Each job group owns what it makes and keeps a purse of bread. The village owns everything no group does. Arrows show goods moving and who pays.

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

Each week a price moves by a factor of `exp(0.3 × (wanted − offered) / (wanted + offered))`. It stays between 0.02× and 50× its value in `Trade.VALUE`.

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

```mermaid
flowchart TD
  T{"Why post an order?"} -- "Upkeep owed, or under half a year in stock" --> O["Order posted"]
  T -- "Project can't gather, harvest or make it" --> O
  T -- "Food under 4 weeks" --> O
  O --> F["Look at settlements within 15 tiles, nearest first"]
  F --> SP{"Seller has surplus?"}
  SP -- "Yes: stock minus a year of upkeep, project needs and 6 weeks of food, never meat, never what it is buying" --> SELL["Sells what the buyer can pay for"]
  SP -- "Nobody does" --> UN["Unmet week counted"]
  SELL --> PAY{"What is bought?"}
  PAY -- "Goods" --> PF["Buyer pays in bread or wheat, keeping 3 weeks of bread"]
  PAY -- "Food" --> PG["Buyer pays in its most plentiful spare goods"]
  PF --> SH["Both loads travel 5 tiles a week"]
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
  Note over B,S: Both loads on carts, 10 tiles at 5 a week
  T->>B: Week 3, 40 stone arrive in the village stock
  T->>S: Week 3, 60 bread arrive in the village stock
  Note over B: Upkeep is paid next week
```

## Food when a village runs short

```mermaid
flowchart TD
  A["A tile's food"] --> B{"Under 4 weeks of eating?"}
  B -- "No" --> OK["Nothing happens"]
  B -- "Yes" --> C["Side neighbours with over 3 weeks hand bread over free"]
  C --> D{"Still under 4 weeks?"}
  D -- "No" --> OK
  D -- "Yes" --> E["Order bread up to 6 weeks from sellers within 15 tiles"]
  E --> G["Pay in its most plentiful spare goods"]
  A --> IN["Inside the tile at mealtime"]
  IN --> IN1["Each group eats its own food, meat first"]
  IN1 --> IN2{"Anyone short?"}
  IN2 -- "No" --> OK
  IN2 -- "Yes" --> IN3["Groups with over 2 weeks of food help, then the village's stock, then anyone's"]
  IN3 --> IN4["Help recorded per job, starving only if the whole tile is out"]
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
3. The hamlet pays in bread or wheat. Both loads arrive after distance ÷ 5 weeks.
4. The stone lands in the village's stock, not any group's.

### Nobody sells stone (long distance)
1. Orders go unmet for 8 weeks, and nobody in range has miners.
2. The nearest partner on hills trains 2 miners as a trade job.
3. If no partner can, a large, well-fed village sends an expedition to found a quarry.

## Where the two systems don't fit yet

- Long-distance trade ignores market prices. Stone selling for 75 locally still ships at 1.5.
- Long-distance sellers take from the village's stock first, then from the groups. The village purse pays the groups at market price when it can.
- Goods and payments that arrive go to the village, not to whoever ordered or sold them.
- There's no direct trade within 5 km yet: each tile is its own market. Direct trade within 5 km is the next step, and merchants will replace long-distance trade after that.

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
| Cart speed | 5 tiles a week | `Trade.TRAVEL_TILES_PER_WEEK` |
| Food a seller keeps | 6 weeks | `Trade.FOOD_KEEP_WEEKS` |
| Bread a buyer keeps when paying | 3 weeks | `Trade.FOOD_SPEND_KEEP_WEEKS` |
| Food that triggers sharing and orders | under 4 weeks | `TileManager.SHARE_WANT_WEEKS` |
| Unmet weeks before commissioning or an expedition | 8 | `TileManager.RESOURCE_SEARCH_WEEKS` |
| Adults needed to send an expedition | 40 | `TileManager.MIN_ADULTS_FOR_COLONY` |
| Years before retrying an expedition | 5 | `TileManager.COLONY_RETRY_YEARS` |
