package chartercurrency;

import chartercurrency.core.KingdomSource;
import charter.api.KingdomView;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

/**
 * A thin wrapper over the {@link KingdomView} Charter binds this mod with. Charter is
 * the source of truth: nothing is cached here, so a change in Charter is seen on the
 * next question.
 *
 * <p>Only loaded once Charter hands over its view (see {@link CharterPaymentProvider}),
 * so a server without Charter never touches {@code charter.api}.
 */
final class CharterKingdomSource implements KingdomSource {

    private final KingdomView view;

    CharterKingdomSource(KingdomView view) {
        this.view = view;
    }

    @Override
    public Optional<String> kingdomOf(UUID player) {
        return view.kingdomOf(player);
    }

    @Override
    public Optional<UUID> lordOf(String kingdomId) {
        return view.lordOf(kingdomId);
    }

    @Override
    public java.util.List<UUID> lordsOf(String kingdomId) {
        try {
            return view.lordsOf(kingdomId);
        } catch (NoSuchMethodError older) {
            // A Charter jar from before two Lords: it knows only the one.
            return view.lordOf(kingdomId).map(java.util.List::of).orElse(java.util.List.of());
        }
    }

    /** Charter decides who may spend: its Withdraw checks the spend right, limit and vote. */
    @Override
    public boolean governsSpending() {
        return true;
    }

    /** Charter's answer from its grants; a Charter jar from before the question falls back to the Lord rule. */
    @Override
    public boolean maySpend(String kingdomId, UUID player, long marks) {
        if (marks <= 0) return false;
        try {
            return view.maySpend(kingdomId, player, marks);
        } catch (NoSuchMethodError older) {
            return lordsOf(kingdomId).contains(player);
        }
    }

    @Override
    public String displayName(String kingdomId) {
        String name = view.displayName(kingdomId);
        return name == null || name.isBlank() ? String.valueOf(kingdomId) : name;
    }

    @Override
    public Collection<String> kingdomIds() {
        return view.orgIds();
    }

    /**
     * Charter's join date for a member, when its jar offers {@code KingdomView.memberSince(UUID)} (asked of
     * owner-charter 2026-11-12). Called by name, so an older Charter jar answers empty.
     */
    @Override
    public java.util.OptionalLong memberSince(UUID player) {
        try {
            Object out = view.getClass().getMethod("memberSince", UUID.class).invoke(view, player);
            if (out instanceof java.util.OptionalLong l) return l;
            if (out instanceof Long l && l > 0) return java.util.OptionalLong.of(l);
        } catch (ReflectiveOperationException | RuntimeException older) {
            // An older Charter jar: no join dates.
        }
        return java.util.OptionalLong.empty();
    }

    @Override
    public boolean knowsLand() {
        try {
            charter.api.CharterAreas.class.getName();
            return true;
        } catch (LinkageError older) {
            // A Charter jar from before the public land map.
            return false;
        }
    }

    /**
     * The kingdom holding a chunk, from Charter's public land map. The map names a kingdom,
     * not its id, so the name is matched back to an id here.
     */
    @Override
    public Optional<String> landOwner(String dimension, int chunkX, int chunkZ) {
        Optional<charter.api.Area> area;
        try {
            area = charter.api.CharterAreas.areaAt(dimension, chunkX, chunkZ);
        } catch (LinkageError older) {
            return Optional.empty();
        }
        if (area.isEmpty()) return Optional.empty();
        String name = area.get().kingdom();
        for (String id : view.orgIds()) {
            if (name.equals(view.displayName(id))) return Optional.of(id);
        }
        return Optional.empty();
    }
}
