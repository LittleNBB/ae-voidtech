---
navigation:
  title: Void Core
  icon: voidcore:power_core
  position: 600
item_ids:
- voidcore:void_core
- voidcore:power_core
- voidcore:void_terminal
- voidcore:void_compat_card
---

# Void Core

## Compress a Void Crystal

Leave a one-block gap directly above bedrock and place obsidian above it. Drop one charged Certus quartz, one Fluix crystal, one copper ingot, one iron ingot, one flint, and one diamond into the gap. Left-click the obsidian. A successful compression consumes the obsidian and the six ingredients and drops a Void Crystal.

## Power an ME network

<Recipe id="voidcore:power_core" />

Place the core next to a connected ME cable. A normal right-click opens its status panel, whether your hand is empty or holding anything (including blocks) — it consumes nothing. The panel shows generation, Void contact, and material consumption.

To feed by hand, sneak and right-click while holding a non-block item. Each click feeds one item from the stack. Sneak to place a hopper on top of the core and use it to feed blocks or larger batches.

Insert a Void Compatibility Card into the core to switch the output to FE. The card stops AE output and gives the core a second way out for its energy, and the two never run at the same time.

With the card in, the core writes FE **straight into the ME network it is attached to**, through the cable or the quantum link:

- **Requires Applied Flux.** Install it and put an **Applied Flux FE storage cell** in a drive on the same **powered** ME network. This is not an AE2 energy cell and not a Redstone cell — FE only moves through the Applied Flux FE cell.
- **Local fallback.** Whatever the cell will not take stays in the core's **local FE buffer**, which the five non-top faces still expose to cables and machines.
- **Small allowance.** Direct storage needs no local capacity: a buffer configured to 0 still feeds the network, and stale FE keeps being pushed out on ticks that generate nothing.

Remove the card to resume AE output. The local buffer is kept as it is.

## Install the upgrade terminal

<Recipe id="voidcore:void_terminal" />

Mount the terminal on a cable on the same powered ME network. Use **Upgrade Tree** to buy upgrades and **Void Core Status** to check the bound core.

When you unlock **Void Extraction**, the core consumes items from the connected ME storage. Put fuel on a dedicated ME network with its own terminal if you want to keep your main storage out of reach.

## Build the sphere and the rings

The **Multiblock Construction** tab lets you build structures in Era II. Select **Materials** on a structure card to check the core's position and how many blocks are still needed. The estimate includes blocks in your main inventory and extractable blocks in ME storage. Move outside the sphere before selecting **Build**.

To keep the core on the network without extending a cable through the sphere, put one half of a paired Quantum Entangled Singularity into the core's quantum slot. Put its matching half in a powered AE2 Quantum Network Bridge outside the build area and connect the terminal to that network.

Build the central sphere before adding either ring. The Matter Conversion Ring and the Void Weaving Ring meet at shared rails and anchors. **Void Core Status** shows the Matter Conversion Ring’s batch size and efficiency bonuses after it forms. Use **Finish** on an assembled Matter Conversion Ring to add the inner panels. If construction stops, clear the indicated obstruction or replenish materials, then resume from the terminal.

Crystal recovery unlocks the first time actual contact reaches 10%. The core recovers one Void Crystal per 100 units of material consumed, or ten per 100 once the Matter Conversion Ring forms. Fractions carry over between batches. Crystals go into the connected ME network, and any held by the core can be claimed from its status screen.

The Void Weaving Ring threads reality and the Void together into a simulated world that cannot be allowed to exist. Use Void Crystals on the assembled ring's controller to advance weaving. As weaving progresses, contact contributes more energy. At 100% weaving, sufficient material input can push contact past 100%. Repairing a broken ring restores its saved weaving progress.

Use a stonecutter to turn conversion rails into weaving frames or inner panels, and conversion coils into weaving filaments.

The weaving frame and filament form the ring. Couplers sit by the two crossings with the Matter Conversion Ring. Four phase alignment stations flank the filament runs, and the controller sits on a low section. Right-click that controller with an empty hand to check the ring or find the first missing block. If you built the earlier ring, select **Materials** and **Build** to add these modules to the existing ring.

Use a stonecutter to turn a conversion junction into a coupler or a weaving filament into a phase aligner. Craft the controller from a conversion ring controller and a weaving filament.
