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

    /**
     * The name of the key {@code id} ({@code key.keyboard.left.shift}, {@code key.keyboard.c}, {@code key.mouse.4}) as
     * keyboards print it, in any language: a letter or a digit as it is, a named key by its English word (Shift, Ctrl,
     * Alt, Tab...), its side left out; a mouse button as the game names it ({@code translated}). The game's own names are
     * of the player's language and the Russian puts the side last, «Shift слева»: its last word, «слева», showed.
     */
    static String keyName(String id, String translated) {
        String prefix = "key.keyboard.";
        if (!id.startsWith(prefix)) {
            return translated;
        }
        String name = id.substring(prefix.length()).replace("left.", "").replace("right.", "").replace('.', ' ');
        if (name.equals("control")) {
            return "Ctrl";
        }
        return name.isEmpty() ? translated : Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }
}
