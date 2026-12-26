package tremor.hollow;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import tremor.Tremor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Saved state of the hollow, in the overworld's storage ({@code data/tremor_hollow.dat}): the events (SPEC 9), with
 * the blocks their players placed, and where the creature ate whom ({@link #ate}). The way back of a player inside is saved with the player instead
 * ({@link HollowManager}), so the two can never disagree after a crash.
 */
final class HollowSavedData extends SavedData {
    static final String NAME = Tremor.MODID + "_hollow";
    private static final SavedData.Factory<HollowSavedData> FACTORY =
            new SavedData.Factory<>(HollowSavedData::new, HollowSavedData::load);

    /** So many places are kept of a player, the latest, each this far from the others at least (blocks). */
    private static final int KEPT = 8;
    private static final double APART = 64;

    private final List<HollowEvent> events = new ArrayList<>();
    private final Map<UUID, List<Origin>> ate = new HashMap<>();

    private HollowSavedData() {
    }

    /** The server's data, created empty (and not written until something changes) if there is none yet. */
    static HollowSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    /** All events, those whose slot is being cleared included. */
    List<HollowEvent> events() {
        return Collections.unmodifiableList(events);
    }

    void add(HollowEvent event) {
        events.add(event);
        setDirty();
    }

    void remove(HollowEvent event) {
        events.remove(event);
        setDirty();
    }

    /** The player's event that is not yet clearing its slot, or null. */
    HollowEvent active(UUID player) {
        for (HollowEvent event : events) {
            if (event.player().equals(player) && event.phase() != HollowEvent.Phase.CLEARING) {
                return event;
            }
        }
        return null;
    }

    /** Where {@code player} was taken into the hollow so far. */
    List<Origin> ate(UUID player) {
        return Collections.unmodifiableList(ate.getOrDefault(player, List.of()));
    }

    void ate(UUID player, Origin at) {
        List<Origin> places = ate.computeIfAbsent(player, id -> new ArrayList<>());
        places.removeIf(o -> o.dimension() == at.dimension()
                && o.position().distanceToSqr(at.position()) < APART * APART);
        places.add(at);
        if (places.size() > KEPT) {
            places.remove(0);
        }
        setDirty();
    }

    /** Events that are not yet clearing their slot. */
    int activeCount() {
        int count = 0;
        for (HollowEvent event : events) {
            if (event.phase() != HollowEvent.Phase.CLEARING) {
                count++;
            }
        }
        return count;
    }

    /** The player's latest event, clearing ones included, or null. */
    HollowEvent latest(UUID player) {
        for (int i = events.size() - 1; i >= 0; i--) {
            if (events.get(i).player().equals(player)) {
                return events.get(i);
            }
        }
        return null;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (HollowEvent event : events) {
            list.add(event.save());
        }
        tag.put("events", list);
        CompoundTag eaten = new CompoundTag();
        ate.forEach((player, places) -> {
            ListTag of = new ListTag();
            places.forEach(place -> of.add(place.save()));
            eaten.put(player.toString(), of);
        });
        tag.put("ate", eaten);
        return tag;
    }

    private static HollowSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        HollowSavedData data = new HollowSavedData();
        for (Tag entry : tag.getList("events", Tag.TAG_COMPOUND)) {
            try {
                data.events.add(HollowEvent.load((CompoundTag) entry));
            } catch (RuntimeException e) {
                Tremor.LOGGER.error("Dropping an unreadable hollow event {}", entry, e);
            }
        }
        CompoundTag eaten = tag.getCompound("ate");
        for (String player : eaten.getAllKeys()) {
            try {
                List<Origin> places = new ArrayList<>();
                for (Tag place : eaten.getList(player, Tag.TAG_COMPOUND)) {
                    places.add(Origin.load((CompoundTag) place));
                }
                data.ate.put(UUID.fromString(player), places);
            } catch (RuntimeException e) {
                Tremor.LOGGER.error("Forgetting unreadable places {} was eaten at", player, e);
            }
        }
        return data;
    }
}
