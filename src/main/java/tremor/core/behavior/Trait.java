package tremor.core.behavior;

/**
 * A trait some tremors have (the owner, 2026-12-10, of the lead's ideas: «1,2,3,4,5 мне в целом нравятся»): the mimic
 * («Пересмешник»), one in eight, and the patient one («Терпеливая»), one in eight, by the tremor's number; the rest
 * have none.
 */
public enum Trait {
    NONE, MIMIC, PATIENT;

    /** The trait of the tremor numbered {@code instance}: its number well mixed, one value in eight each. */
    public static Trait of(int instance) {
        int h = instance * 0x9E3779B9;
        h ^= h >>> 15;
        h *= 0x85EBCA6B;
        h ^= h >>> 13;
        return switch (h & 7) {
            case 0 -> MIMIC;
            case 1 -> PATIENT;
            default -> NONE;
        };
    }
}
