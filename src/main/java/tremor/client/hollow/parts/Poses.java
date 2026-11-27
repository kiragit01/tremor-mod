package tremor.client.hollow.parts;

import tremor.hollow.parts.PartRules;

/**
 * How each of the hollow's parts stands at a moment (a mock of the look, {@code tremor.hollow.parts.HollowParts}): for
 * every texel of one of its {@link Tile}s, how high it stands now and which look it takes, from what has happened to
 * the part (its breath, a stroke's flinch, its bursting, the slack running along its cord, its withering). And the
 * looks themselves: which texture a texel's pixel comes from, how dark, whether it is lit from within. Plain Java:
 * {@link PartsRenderer} draws what this says, and the pictures of {@code LooksTest} show it without the game.
 */
public final class Poses {
    /** The textures of the looks, under {@code tremor:block/}. */
    public static final String[] TEXTURES = {"lair_vein", "lair_vein_dim", "lair_vein_lit", "lair_grip_lit", "lair_grip_burst"};
    /**
     * The looks a texel takes. The flesh at rest is the web's own dim red, which the hollow's light shows, its crests
     * the lit flesh's red darkened (not lit from within); the lair's dark flesh (all but black there) only for grooves
     * and edges. {@link #EMBER} and {@link #GLOW} are a glint of the flesh, lit from within but deep red, far from the
     * light of a signal ({@link #LIT}) or of a place to strike ({@link #HOT}). {@link #SKIN} and its like are the
     * rock's own surface; {@link #SEAM} is the flesh showing in that skin's creases, and {@link #CREST} (the very
     * crest of a turn, a blade or a strand: as {@link #BRIGHT}) stays flesh in it too, where the skin has split.
     */
    public static final int RIM = 0, DARK = 1, BODY = 2, BRIGHT = 3, GLOW = 4, LIT = 5, HOT = 6, DEAD = 7, PIT = 8, SKIN = 9,
            SKIN_LIGHT = 10, SKIN_DEAD = 11, SEAM = 12, EMBER = 13, SKIN_SHADE = 14, CREST = 15;
    /** Each look's texture (an index into {@link #TEXTURES}; -1: its rock's own), its tone, whether it is lit from within. */
    public static final int[] SPRITE = {0, 1, 1, 2, 1, 2, 3, 1, 4, -1, -1, -1, 1, 1, -1, 2};
    public static final float[] TONE = {1f, 0.55f, 0.9f, 0.62f, 1.3f, 1f, 1f, 0.4f, 0.8f, 1f, 1.14f, 0.62f, 0.9f, 0.95f, 0.8f,
            0.62f};
    public static final boolean[] GLOWS = {false, false, false, false, true, true, true, false, false, false, false, false,
            false, true, false, false};
    /** A signal along a cord is this long (blocks). */
    private static final double SIGNAL_BAND = 0.9;
    /** Of a part's crest texels this share glints, each this share of its own slow turn (ticks a turn, least and most). */
    private static final double GLINTS = 0.45, GLINT_ON = 0.5, GLINT_TURN = 50, GLINT_TURN_MOST = 95;

    private Poses() {
    }

    /**
     * A look as the family draws it: in the skin family the flesh of every part is its rock's own surface raised, and
     * only its grooves, its gash and its light are flesh.
     */
    private static int in(int family, int look) {
        if (family != Looks.SKIN) {
            return look;
        }
        return switch (look) {
            case BODY -> SKIN;
            case DARK -> SKIN_SHADE;
            case BRIGHT -> SKIN_LIGHT;
            case DEAD -> SKIN_DEAD;
            case RIM -> SEAM;
            default -> look;
        };
    }

    /** A texel's look at rest by what it is. */
    private static int rest(int role) {
        return role == Tile.RIM ? RIM : role == Tile.CREST ? CREST : role == Tile.BRIGHT ? BRIGHT : role == Tile.SHADE ? DARK
                : BODY;
    }

    /**
     * The glint of a living part's crest texel at {@code now}: {@code look} itself for most, and for a few of them
     * (by the texel's own number) {@link #EMBER} and then {@link #GLOW} for a share of its own slow turn, each out of
     * step with the others. Hard texels lit from within, as sculk's specks are: what shows a part in the hollow's dark
     * between the events, and tells it from the web, which is lit only by a beat.
     */
    private static int glint(Tile tile, int c, int look, double now) {
        double n = tile.n[c];
        if (tile.role[c] != Tile.CREST || n < 1 - GLINTS) {
            return look;
        }
        double own = n * 977 % 1, turn = GLINT_TURN + (GLINT_TURN_MOST - GLINT_TURN) * (n * 131 % 1);
        double at = (now / turn + own) % 1;
        return at > GLINT_ON ? look : at < 0.08 || at > GLINT_ON - 0.08 ? EMBER : GLOW;
    }

    /**
     * A boil's cord at {@code now}: alive it swells slowly along its length; cut ({@code gone}: the ticks since its
     * boil burst, negative while it is whole), the slack runs along it from the boil, a last lit twitch at its front,
     * the cord behind it dark and sagging, then dead and falling away texel by texel, its edges first.
     */
    public static void cord(Tile tile, int family, double now, double gone, float[] high, int[] look) {
        cord(tile, family, now, gone, -1, high, look);
    }

    /**
     * As above, with a signal running along it from its root ({@code signal}: blocks from the root its front has come,
     * {@link PartRules#signal}; negative: none): a short band of lit flesh, swelling a little where raised, which the
     * eye follows from what heard to what answers.
     */
    public static void cord(Tile tile, int family, double now, double gone, double signal, float[] high, int[] look) {
        boolean raised = family != Looks.WEB;
        double front = gone >= 0 ? Math.max(0, gone - PartRules.BURST_TICKS) / 20 * PartRules.SLACK_SPEED : -1;
        for (int c = 0; c < 256; c++) {
            look[c] = -1;
            if (!tile.has(c) || tile.arc[c] < 0.2) {
                continue; // none, or under the boil
            }
            double s = tile.arc[c], h = tile.h[c];
            int l = glint(tile, c, rest(tile.role[c]), now);
            if (raised && tile.role[c] != Tile.RIM) {
                h += 0.3 * Math.sin(2 * Math.PI * (s / 1.6 - now / 50));
            }
            if (signal >= 0 && s <= signal && s > signal - SIGNAL_BAND) {
                l = tile.role[c] == Tile.RIM ? GLOW : LIT;
                h += raised ? 0.6 : 0;
            }
            if (front >= 0 && s <= front + 0.35) {
                double behind = (front - s) / PartRules.SLACK_SPEED * 20 / PartRules.WITHER_TICKS;
                if (behind < 0) {
                    l = tile.role[c] == Tile.RIM ? DARK : LIT;
                    h += raised ? 0.5 : 0;
                } else {
                    if (behind >= 1 || tile.n[c] < (behind - 0.2) / 0.8 * (tile.role[c] == Tile.RIM ? 1.5 : 1)) {
                        continue;
                    }
                    l = behind < 0.2 ? DARK : DEAD;
                    h *= 1 - 0.67 * Math.min(1, behind / 0.3);
                }
            }
            high[c] = (float) h;
            look[c] = in(family, l);
        }
    }

    /**
     * A boil at {@code now}: it breathes, its gash beats hot; a stroke ({@code hits} of them so far, the last
     * {@code sinceHit} ticks ago) squashes it for a moment and tears the gash wider; bursting ({@code gone}: the ticks
     * since, negative while it is whole) it tears open from the middle out in a flare and leaves a dark pit in a ragged
     * dead rim. {@code reach}: how far its texels lie from its middle at most; {@code id}: its own, for its own beat.
     */
    public static void bud(Tile tile, int family, double reach, double now, int id, int hits, double sinceHit, double gone,
                           float[] high, int[] look) {
        boolean raised = family != Looks.WEB;
        double beat = (now + id * 7) % 26, thump = beat < 3 ? beat / 3 : Math.exp(-(beat - 3) / 6);
        double breath = 1 + 0.07 * Math.sin(now / 36 * 2 * Math.PI);
        double flinch = sinceHit / PartRules.FLINCH_TICKS;
        double squash = flinch >= 0 && flinch < 1 ? 1 - 0.45 * Math.sin(Math.PI * flinch) * (1 - flinch) : 1;
        double burst = gone >= 0 ? Math.min(1, gone / PartRules.BURST_TICKS) : -1;
        for (int c = 0; c < 256; c++) {
            look[c] = -1;
            if (!tile.has(c)) {
                continue;
            }
            int role = tile.role[c];
            double h = tile.h[c], r = tile.arc[c], n = tile.n[c];
            int l;
            if (tile.group[c] > 0) {
                l = burst > 0.5 ? DEAD : rest(role); // a root
            } else if (burst < 0) {
                h = h * breath * squash + (raised ? 0.5 : 0.25) * thump * (role == Tile.CORE || role == Tile.HALO ? 1 : 0.4);
                l = switch (role) {
                    case Tile.CORE -> thump > 0.3 || hits > 0 ? HOT : LIT;
                    case Tile.HALO -> hits > 0 && n < 0.45 * hits ? HOT : thump > 0.5 ? LIT : GLOW;
                    case Tile.BRIGHT -> hits > 0 && r < 1.6 + 0.9 * hits && n < 0.6 ? LIT : BRIGHT;
                    case Tile.BODY -> hits > 0 && r < 1.6 + 0.9 * hits && n < 0.5 ? LIT : BODY;
                    default -> rest(role);
                };
            } else if (role == Tile.RIM) {
                if (n > 0.78) {
                    continue;
                }
                l = burst > 0.4 ? DEAD : DARK;
                h = Math.min(h, 1 + (1 - burst));
            } else if (r + (n - 0.5) * 1.6 < burst * (reach + 1.5)) {
                if (r > 2.7) {
                    continue; // torn away
                }
                l = PIT;
                h = 0;
            } else {
                l = HOT; // the flare, while it tears
                h += 1 - burst;
            }
            high[c] = (float) h;
            look[c] = in(family, l);
        }
    }

    /**
     * A plate at {@code now} ({@link Looks#plate}): at rest its ring breathes a little and a few specks glint; pressed
     * ({@code pressed}: ticks since, negative while up) its ring lights from within, beating, and its mouth darkens:
     * what holds the plug open.
     */
    public static void plate(Tile tile, double now, double pressed, float[] high, int[] look) {
        double beat = pressed >= 0 ? 0.5 + 0.5 * Math.sin(pressed / 6 * 2 * Math.PI) : 0;
        for (int c = 0; c < 256; c++) {
            look[c] = -1;
            if (!tile.has(c)) {
                continue;
            }
            int role = tile.role[c], l = glint(tile, c, rest(role), now);
            if (pressed >= 0 && tile.group[c] == 0 && role != Tile.RIM) {
                l = tile.n[c] < 0.35 + 0.5 * beat ? LIT : GLOW;
            } else if (pressed >= 0 && tile.group[c] == 1) {
                l = PIT;
            }
            high[c] = tile.h[c];
            look[c] = l;
        }
    }

    /**
     * The smear round a plug ({@link Looks#smear}): still, and it stays as it is when the plug opens (darkened from the
     * plug out once it had let go, it was taken for not drawn at all by one walking through: the owner, 2026-11-27).
     */
    public static void smear(Tile tile, int family, float[] high, int[] look) {
        for (int c = 0; c < 256; c++) {
            look[c] = -1;
            if (tile.has(c)) {
                high[c] = tile.h[c];
                look[c] = in(family, rest(tile.role[c]));
            }
        }
    }

    /**
     * A plug at {@code now}: shut, its lips swell and sink against each other and purse, the hole in their middle
     * opening and shutting a little; let go ({@code gone}: the ticks since, negative while it is shut) it withers open
     * from its middle out, the flesh at the opening's edge dead and shrunk, shreds of its rim left on the rock.
     */
    public static void plug(Tile tile, int family, double reach, double now, int id, double gone, float[] high, int[] look) {
        boolean raised = family != Looks.WEB;
        double open = gone >= 0 ? Math.pow(Math.min(1.2, gone / PartRules.PLUG_OPEN_TICKS), 0.8) * (reach + 4) : -1;
        double purse = Math.sin(now / 38 * 2 * Math.PI + id);
        for (int c = 0; c < 256; c++) {
            look[c] = -1;
            if (!tile.has(c)) {
                continue;
            }
            int role = tile.role[c];
            double h = tile.h[c], edge = tile.arc[c] + (tile.n[c] - 0.5) * 4;
            int l = open < 0 ? glint(tile, c, rest(role), now) : rest(role);
            boolean rim = tile.group[c] >= Looks.RIM_GROUP;
            if (raised && !rim) {
                if (tile.arc[c] < 3.2 + 1.2 * purse + tile.n[c]) {
                    continue; // the hole its blades purse round
                }
                h += 0.45 * Math.sin(now / 44 * 2 * Math.PI + tile.group[c] * 2.1) + 0.6 * purse * Math.max(0, 1 - tile.arc[c] / 7);
            }
            if (open >= 0) {
                if (rim) {
                    if (edge < open && tile.n[c] > 0.3) {
                        continue;
                    }
                    l = edge < open + 5 ? DEAD : l;
                    h = edge < open ? Math.min(h, 1) : h;
                } else if (edge < open) {
                    continue;
                } else if (edge < open + 5) {
                    h *= 0.4 + 0.12 * (edge - open);
                    l = DEAD;
                }
            }
            high[c] = (float) h;
            look[c] = in(family, l);
        }
    }
}
