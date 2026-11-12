package tremor.core.depth;

import java.util.ArrayList;
import java.util.List;

/**
 * The creature as it is ({@link DepthBody}: 640 long, a blunt head, a long taper), with its maw open as in the chase
 * at the tip of its head: the funnel 12 round and 12 deep, narrowing to a quarter, darker down the throat, three rows
 * of pale teeth round its rim (the chase's numbers, {@code DepthRenderer.MAW_RADIUS} and {@code MAW_DEEP}).
 */
public final class DepthTeardrop implements DepthForm {
    public static final DepthTeardrop INSTANCE = new DepthTeardrop();
    private static final double MAW = 12, DEEP = 12;
    private List<double[]> pieces;

    private DepthTeardrop() {
    }

    @Override
    public double[] bounds() {
        return new double[]{-8, DepthBody.LENGTH, -DepthBody.HALF, DepthBody.HALF, -DepthBody.HALF, DepthBody.HALF};
    }

    @Override
    public double outside(double u, double v, double w) {
        return Math.max(DepthBody.outside(u, v, w), -DepthForm.mawCavity(u, v, w, 0, 0, 0, MAW, DEEP));
    }

    @Override
    public double closed(double u, double v, double w) {
        return DepthBody.outside(u, v, w);
    }

    @Override
    public double[] maw() {
        return new double[]{0, 0, 0, MAW, DEEP};
    }

    @Override
    public double shade(double u, double v, double w) {
        return DepthForm.throatShade(u, v, w, 0, 0, 0, MAW, DEEP);
    }

    @Override
    public double[] eye() {
        return DepthForm.surface(this::outside, DepthBody.EYE_U, 0, 0, 0, Math.sin(DepthBody.EYE_THETA),
                Math.cos(DepthBody.EYE_THETA));
    }

    @Override
    public synchronized List<double[]> pieces() {
        if (pieces == null) {
            pieces = new ArrayList<>();
            DepthForm.teeth(this, pieces, 0, 0, MAW, -4, 6, 1);
        }
        return pieces;
    }
}
