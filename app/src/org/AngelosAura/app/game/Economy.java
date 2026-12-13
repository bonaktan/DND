package org.AngelosAura.app.game;

/**
 * Records the permanent upgrades bought with XP during a run.
 *
 * <p>Derives spending from the two upgrade counts and two tool unlocks. Time: O(1) average and worst case.<br>
 * Space: O(1) average and worst case.
 */
public record Economy(int strength, int speed, boolean routeGuide, boolean notebook) {
    public static final Economy EMPTY = new Economy(0, 0, false, false);

    /** Defines each shop offer and its price in XP. */
    public enum Offer {
        STRENGTH("Strength", 5, "+10 max HP and +5 sword damage"),
        SPEED("Speed", 5, "+15% of base movement speed"),
        ROUTE_GUIDE("Route Guide", 8, "G guides you around mobs and fresh orbs"),
        NOTEBOOK("Pen and Paper", 12, "Tab opens your door notes");

        public final String label;
        public final int price;
        public final String description;

        /** Associates an offer with its displayed price and effect. */
        Offer(String label, int price, String description) {
            this.label = label;
            this.price = price;
            this.description = description;
        }
    }

    /** Rejects negative upgrade counts when constructing or loading progression. */
    public Economy {
        if (strength < 0 || speed < 0) {
            throw new IllegalArgumentException("Invalid upgrade counts");
        }
    }

    /** Derives how much XP has been spent on the recorded purchases. */
    public long spentXp() {
        return (long) strength * Offer.STRENGTH.price
                + (long) speed * Offer.SPEED.price
                + (routeGuide ? Offer.ROUTE_GUIDE.price : 0)
                + (notebook ? Offer.NOTEBOOK.price : 0);
    }

    /** Reports whether a one-time tool offer has already been purchased. */
    public boolean owns(Offer offer) {
        return (offer == Offer.ROUTE_GUIDE && routeGuide) || (offer == Offer.NOTEBOOK && notebook);
    }

    /** Reports whether the offer is affordable with the supplied balance and can still be purchased. */
    public boolean canBuy(Offer offer, long availableXp) {
        return availableXp >= offer.price && !owns(offer);
    }

    /** Records an affordable purchase or returns the current upgrades if it is unavailable. */
    public Economy buy(Offer offer, int earnedXp) {
        if (!canBuy(offer, earnedXp - spentXp())) {
            return this;
        }
        return switch (offer) {
            case STRENGTH -> new Economy(strength + 1, speed, routeGuide, notebook);
            case SPEED -> new Economy(strength, speed + 1, routeGuide, notebook);
            case ROUTE_GUIDE -> new Economy(strength, speed, true, notebook);
            case NOTEBOOK -> new Economy(strength, speed, routeGuide, true);
        };
    }
}
