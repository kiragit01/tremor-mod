package tremor.client.hint;

/**
 * When a hint at the spot begins to show ({@link SpotHints}), plain Java: the first time this player meets a thing,
 * once they have been by it {@code first} ticks; whenever they stay by it {@code idle} ticks with nothing of it done;
 * or when its place says it is due. Ticks are game time; {@code -1} for {@code first} or {@code idle}: never so.
 */
final class HintRules {
    private HintRules() {
    }

    /**
     * Why a thing not showing begins to show at {@code now}, met at {@code metAt} and last done a step of at
     * {@code movedAt} (or never: {@link Long#MIN_VALUE}), {@code learnt} by this player or not; null: not yet.
     */
    static String why(boolean due, int first, int idle, long now, long metAt, long movedAt, boolean learnt) {
        if (due) {
            return "due";
        }
        if (first >= 0 && now - metAt >= first && !learnt) {
            return "met the first time";
        }
        return idle >= 0 && now - Math.max(metAt, movedAt) >= idle ? "nothing done a while" : null;
    }
}
