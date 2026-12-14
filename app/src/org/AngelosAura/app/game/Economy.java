package org.AngelosAura.app.game;

import java.util.List;

/**
 * Records what the player has bought with XP during a run.
 *
 * <p>Derives spending from upgrade counts, tool purchases, and the XP spent on consumables. Time: O(1) average and worst case.<br>
 * Space: O(1) average and worst case.
 */
public record Economy(int strength, int speed, boolean routeGuide, boolean notebook, boolean calculator, int potionXp) {
    public static final Economy EMPTY = new Economy(0, 0, false, false, false);

    /** Defines each shop offer, its price in XP, and any inventory item it grants. */
    public enum Offer {
        STRENGTH("Strength", 5, "+10 max HP and +5 sword damage", null),
        SPEED("Speed", 5, "+15% of base movement speed", null),
        ROUTE_GUIDE("Route Guide", 8, "Hold to show a route in Pacman", "route-guide"),
        NOTEBOOK("Pen and Paper", 12, "Hold to open your door notes", "pen-and-paper"),
        CALCULATOR("Calculator", 10, "Hold to open an arithmetic calculator", "calculator"),
        STRENGTH_POTION("Strength Potion", 4, "+15 sword damage for 20 seconds", "strength-potion"),
        SPEED_POTION("Speed Potion", 4, "+30% movement speed for 20 seconds", "speed-potion"),
        HEALTH_POTION("Health Potion", 3, "Restores up to 40 HP", "health-potion");

        public static final List<Offer> POTIONS = List.of(STRENGTH_POTION, SPEED_POTION, HEALTH_POTION);

        public final String label;
        public final int price;
        public final String description;
        public final String itemId;

        /** Associates an offer with its displayed price, effect, and optional item ID in constant time and space. */
        Offer(String label, int price, String description, String itemId) {
            this.label = label;
            this.price = price;
            this.description = description;
            this.itemId = itemId;
        }

        /** Reports whether the offer is a consumable potion in constant time and space. */
        public boolean isPotion() {
            return POTIONS.contains(this);
        }
    }

    /** Creates a record of upgrades bought before any potions in constant time and space. */
    public Economy(int strength, int speed, boolean routeGuide, boolean notebook, boolean calculator) {
        this(strength, speed, routeGuide, notebook, calculator, 0);
    }

    /** Rejects negative purchase counts or spending in constant time and space. */
    public Economy {
        if (strength < 0 || speed < 0 || potionXp < 0) {
            throw new IllegalArgumentException("Invalid purchase totals");
        }
    }

    /**
     * Derives how much XP has been spent on the recorded purchases.
     *
     * <p>Time: O(1) average and worst case for the fixed set of offers.<br>
     * Space: O(1) average and worst case.
     */
    public long spentXp() {
        return (long) strength * Offer.STRENGTH.price
                + (long) speed * Offer.SPEED.price
                + (routeGuide ? Offer.ROUTE_GUIDE.price : 0)
                + (notebook ? Offer.NOTEBOOK.price : 0)
                + (calculator ? Offer.CALCULATOR.price : 0)
                + potionXp;
    }

    /**
     * Reports whether a one-time tool offer has already been purchased.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    public boolean owns(Offer offer) {
        return switch (offer) {
            case ROUTE_GUIDE -> routeGuide;
            case NOTEBOOK -> notebook;
            case CALCULATOR -> calculator;
            case STRENGTH, SPEED, STRENGTH_POTION, SPEED_POTION, HEALTH_POTION -> false;
        };
    }

    /** Reports whether the offer is affordable with the supplied balance and can still be purchased. */
    public boolean canBuy(Offer offer, long availableXp) {
        return availableXp >= offer.price && !owns(offer);
    }

    /**
     * Records an affordable purchase or returns the current upgrades if it is unavailable.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    public Economy buy(Offer offer, int earnedXp) {
        if (!canBuy(offer, earnedXp - spentXp())) {
            return this;
        }
        return switch (offer) {
            case STRENGTH -> new Economy(strength + 1, speed, routeGuide, notebook, calculator, potionXp);
            case SPEED -> new Economy(strength, speed + 1, routeGuide, notebook, calculator, potionXp);
            case ROUTE_GUIDE -> new Economy(strength, speed, true, notebook, calculator, potionXp);
            case NOTEBOOK -> new Economy(strength, speed, routeGuide, true, calculator, potionXp);
            case CALCULATOR -> new Economy(strength, speed, routeGuide, notebook, true, potionXp);
            case STRENGTH_POTION, SPEED_POTION, HEALTH_POTION ->
                    new Economy(strength, speed, routeGuide, notebook, calculator, potionXp + offer.price);
        };
    }
}
