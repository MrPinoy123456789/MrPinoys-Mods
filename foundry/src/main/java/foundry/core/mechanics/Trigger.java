package foundry.core.mechanics;

import java.util.Arrays;
import java.util.List;

/** When a mechanic runs. A closed set; definitions can only name these. */
public enum Trigger {
    ON_USE("on_use"),
    ON_HIT_ENTITY("on_hit_entity"),
    /** Left click: a swing that starts from rest, with the item in the main hand. Not a melee hit and not mining. */
    ON_SWING("on_swing"),
    /** A bolt launched by this item landed on a living entity. The mechanic's {@code tag} picks which bolt. */
    ON_BOLT_HIT("on_bolt_hit"),
    /**
     * A parry opened by this item's {@code parry} action stopped a melee hit or a projectile. The attacker is the entity
     * struck ({@code target "hit"}); it runs only when there is a living attacker close enough to answer.
     */
    ON_PARRY("on_parry"),
    /**
     * A shield made from this item (a base item that blocks, such as minecraft:shield) blocked a hit while raised. The
     * attacker is the entity struck ({@code target "hit"}); it runs only when there is a living attacker close enough.
     */
    ON_BLOCK("on_block"),
    /** Once a second while the item is worn in a worn slot (see worn_slots); it carries no hit and no cooldown of its own. */
    WHILE_WORN("while_worn"),
    /** Once a second while the item is in the main hand (the Crown Mace's glow); no hit and no cooldown of its own. */
    WHILE_HELD("while_held"),
    /**
     * Every few ticks (HeldPowers.EVERY) while the wielder holds right click on this item: a spear's charge, a hold to
     * load or slam. No hit, no cooldown of its own; for trails and for rooting the wielder while they wind up.
     */
    WHILE_CHARGING("while_charging"),
    /**
     * The wielder killed something with this item in the main hand (a blow, or a power of the item). It runs at the end
     * of that tick; {@code target "hit"} is the one slain, good for a sound or particles where it fell.
     */
    ON_KILL("on_kill"),
    /**
     * The wielder, with this item in the main hand, was hurt by a living attacker (a blow, a shot or a spell; the
     * melee_hit condition asks for a blow). {@code target "hit"} is the attacker. A passive: never shown on the ability
     * line (the Thornglaive's Briar Ward, owner 2026-11-14).
     */
    ON_HURT("on_hurt"),
    /** The item was eaten or drunk to the end (an item with a consume field). No hit, no cooldown of its own. */
    ON_CONSUME("on_consume"),
    /** Once a second while the item is in the off hand (the sea charms); no hit and no cooldown of its own. */
    WHILE_OFFHAND("while_offhand"),
    /** The holder caught something fishing, with this item in the off hand (the Conch Charm); once per catch. */
    ON_FISH("on_fish");

    public final String id;

    Trigger(String id) {
        this.id = id;
    }

    public static Trigger byId(String id) {
        for (Trigger t : values()) if (t.id.equals(id)) return t;
        return null;
    }

    public static List<String> ids() {
        return Arrays.stream(values()).map(t -> t.id).toList();
    }
}
