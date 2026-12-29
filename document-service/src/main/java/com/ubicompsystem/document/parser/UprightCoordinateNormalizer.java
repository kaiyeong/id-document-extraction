package com.ubicompsystem.document.parser;

import com.ubicompsystem.document.model.MrzCandidate;
import com.ubicompsystem.document.model.OcrTextBlock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Converts OCR bounding-box coordinates from any rotated card orientation (0/90/180/270 deg
 * and small skew such as +/-6 deg) into a single upright, positive (u, v) coordinate frame
 * sorted in reading order (top-to-bottom, left-to-right).
 *
 * Original provider blocks and candidates are never mutated so debug output retains raw boxes.
 */
public final class UprightCoordinateNormalizer {

    private static final Pattern POSTCODE_PATTERN = Pattern.compile("\\b\\d{5}\\b");
    private static final Pattern MYKAD_IC_PATTERN = Pattern.compile("\\b\\d{6}-?\\d{2}-?\\d{4}\\b");

    private UprightCoordinateNormalizer() {
    }

    public static class NormalizedLayout {
        private final List<OcrTextBlock> textBlocks;
        private final List<MrzCandidate> mrzCandidates;
        private final int coarseRotationDegrees;
        private final double skewDegrees;

        public NormalizedLayout(
                List<OcrTextBlock> textBlocks,
                List<MrzCandidate> mrzCandidates,
                int coarseRotationDegrees,
                double skewDegrees) {
            this.textBlocks = textBlocks;
            this.mrzCandidates = mrzCandidates;
            this.coarseRotationDegrees = coarseRotationDegrees;
            this.skewDegrees = skewDegrees;
        }

        public List<OcrTextBlock> getTextBlocks() {
            return textBlocks;
        }

        public List<MrzCandidate> getMrzCandidates() {
            return mrzCandidates;
        }

        public int getCoarseRotationDegrees() {
            return coarseRotationDegrees;
        }

        public double getSkewDegrees() {
            return skewDegrees;
        }
    }

    public static NormalizedLayout normalize(
            List<OcrTextBlock> rawBlocks,
            List<MrzCandidate> rawCandidates) {

        List<OcrTextBlock> blocks = rawBlocks != null ? rawBlocks : Collections.<OcrTextBlock>emptyList();
        List<MrzCandidate> candidates = rawCandidates != null ? rawCandidates : Collections.<MrzCandidate>emptyList();

        if (!hasEnoughBoxes(blocks)) {
            return new NormalizedLayout(new ArrayList<OcrTextBlock>(blocks), new ArrayList<MrzCandidate>(candidates), 0, 0.0);
        }

        int coarseDeg = detectCoarseRotation(blocks, candidates);
        double skewRad = detectResidualSkewRadians(blocks, coarseDeg);

        // Compute global shift so all transformed coordinates are >= 0
        double minU = Double.MAX_VALUE;
        double minV = Double.MAX_VALUE;
        for (OcrTextBlock tb : blocks) {
            if (isValidBox(tb.getBoundingBox())) {
                for (List<Double> pt : tb.getBoundingBox()) {
                    double[] uv = transformPoint(pt.get(0), pt.get(1), coarseDeg, skewRad);
                    if (uv[0] < minU) minU = uv[0];
                    if (uv[1] < minV) minV = uv[1];
                }
            }
        }
        for (MrzCandidate mc : candidates) {
            if (isValidBox(mc.getBoundingBox())) {
                for (List<Double> pt : mc.getBoundingBox()) {
                    double[] uv = transformPoint(pt.get(0), pt.get(1), coarseDeg, skewRad);
                    if (uv[0] < minU) minU = uv[0];
                    if (uv[1] < minV) minV = uv[1];
                }
            }
        }
        if (minU == Double.MAX_VALUE) {
            minU = 0.0;
            minV = 0.0;
        }

        List<OcrTextBlock> outBlocks = new ArrayList<OcrTextBlock>(blocks.size());
        for (OcrTextBlock tb : blocks) {
            outBlocks.add(new OcrTextBlock(
                    tb.getText(),
                    tb.getConfidence(),
                    transformBox(tb.getBoundingBox(), coarseDeg, skewRad, minU, minV)));
        }

        List<MrzCandidate> outCandidates = new ArrayList<MrzCandidate>(candidates.size());
        for (MrzCandidate mc : candidates) {
            MrzCandidate copy = new MrzCandidate(
                    mc.getText(),
                    mc.getConfidence(),
                    transformBox(mc.getBoundingBox(), coarseDeg, skewRad, minU, minV));
            copy.setRefinedText(mc.getRefinedText());
            copy.setRefinedConfidence(mc.getRefinedConfidence());
            copy.setRefineMismatch(mc.getRefineMismatch());
            outCandidates.add(copy);
        }

        final double bucketSize = computeLineBucketSize(outBlocks);
        Collections.sort(outBlocks, new Comparator<OcrTextBlock>() {
            @Override
            public int compare(OcrTextBlock a, OcrTextBlock b) {
                if (!isValidBox(a.getBoundingBox()) || !isValidBox(b.getBoundingBox())) {
                    return 0;
                }
                long rowA = Math.round(centerY(a.getBoundingBox()) / bucketSize);
                long rowB = Math.round(centerY(b.getBoundingBox()) / bucketSize);
                if (rowA != rowB) {
                    return Long.compare(rowA, rowB);
                }
                return Double.compare(minX(a.getBoundingBox()), minX(b.getBoundingBox()));
            }
        });

        Collections.sort(outCandidates, new Comparator<MrzCandidate>() {
            @Override
            public int compare(MrzCandidate a, MrzCandidate b) {
                if (!isValidBox(a.getBoundingBox()) || !isValidBox(b.getBoundingBox())) {
                    return 0;
                }
                return Double.compare(centerY(a.getBoundingBox()), centerY(b.getBoundingBox()));
            }
        });

        return new NormalizedLayout(outBlocks, outCandidates, coarseDeg, Math.toDegrees(skewRad));
    }

    private static int detectCoarseRotation(List<OcrTextBlock> blocks, List<MrzCandidate> candidates) {
        int vertCount = 0;
        int horizCount = 0;
        for (OcrTextBlock tb : blocks) {
            String t = tb.getText() != null ? tb.getText().trim() : "";
            if (t.length() < 4 || !isValidBox(tb.getBoundingBox())) {
                continue;
            }
            double[] rect = toAxisRect(tb.getBoundingBox());
            double w = rect[2] - rect[0];
            double h = rect[3] - rect[1];
            if (h > w * 1.2) {
                vertCount++;
            } else if (w > h * 1.2) {
                horizCount++;
            }
        }

        boolean isVertical = vertCount > horizCount;
        List<Double> topCoords = new ArrayList<Double>();
        List<Double> bottomCoords = new ArrayList<Double>();
        List<Double> icCoords = new ArrayList<Double>();
        List<Double> addrCoords = new ArrayList<Double>();

        for (OcrTextBlock tb : blocks) {
            if (!isValidBox(tb.getBoundingBox())) {
                continue;
            }
            String upper = tb.getText() != null ? tb.getText().toUpperCase(Locale.ENGLISH) : "";
            double coord = isVertical ? centerX(tb.getBoundingBox()) : centerY(tb.getBoundingBox());
            if (isTopAnchor(upper)) {
                topCoords.add(coord);
            }
            if (isBottomAnchor(upper)) {
                bottomCoords.add(coord);
            }
            if (MYKAD_IC_PATTERN.matcher(upper).find()) {
                icCoords.add(coord);
            }
            if (POSTCODE_PATTERN.matcher(upper).find() && !MYKAD_IC_PATTERN.matcher(upper).find()) {
                addrCoords.add(coord);
            }
        }
        for (MrzCandidate mc : candidates) {
            if (!isValidBox(mc.getBoundingBox())) {
                continue;
            }
            double coord = isVertical ? centerX(mc.getBoundingBox()) : centerY(mc.getBoundingBox());
            bottomCoords.add(coord);
        }

        double topMean = !topCoords.isEmpty() ? mean(topCoords) : mean(icCoords);
        double botMean = !bottomCoords.isEmpty() ? mean(bottomCoords) : mean(addrCoords);
        boolean hasOrder = (!Double.isNaN(topMean) && !Double.isNaN(botMean));

        if (isVertical) {
            // Card rotated 90 CW has header at LARGER X -> rotate -90 (coarseDeg = 90)
            // Card rotated 270 CW (90 CCW) has header at SMALLER X -> rotate +90 (coarseDeg = 270)
            if (hasOrder && topMean > botMean) {
                return 90;
            }
            return 270;
        }
        // Horizontal: if header/IC is below footer/MRZ -> upside down (180)
        if (hasOrder && topMean > botMean) {
            return 180;
        }
        return 0;
    }

    private static double detectResidualSkewRadians(List<OcrTextBlock> blocks, int coarseDeg) {
        List<Double> angles = new ArrayList<Double>();
        for (OcrTextBlock tb : blocks) {
            String t = tb.getText() != null ? tb.getText().trim() : "";
            if (t.length() < 4 || !isValidBox(tb.getBoundingBox()) || tb.getBoundingBox().size() < 4) {
                continue;
            }
            List<List<Double>> box = tb.getBoundingBox();
            double[] p0 = coarseRotate(box.get(0).get(0), box.get(0).get(1), coarseDeg);
            double[] p1 = coarseRotate(box.get(1).get(0), box.get(1).get(1), coarseDeg);
            double[] p3 = coarseRotate(box.get(3).get(0), box.get(3).get(1), coarseDeg);

            double wx = p1[0] - p0[0], wy = p1[1] - p0[1];
            double hx = p3[0] - p0[0], hy = p3[1] - p0[1];
            double wLen = Math.hypot(wx, wy);
            double hLen = Math.hypot(hx, hy);
            double dx = wLen >= hLen ? wx : hx;
            double dy = wLen >= hLen ? wy : hy;
            if (Math.hypot(dx, dy) < 20.0) {
                continue;
            }
            if (dx < 0) {
                dx = -dx;
                dy = -dy;
            }
            double ang = Math.atan2(dy, dx);
            if (Math.abs(ang) <= Math.toRadians(30.0)) {
                angles.add(ang);
            }
        }
        if (angles.isEmpty()) {
            return 0.0;
        }
        Collections.sort(angles);
        double median = angles.get(angles.size() / 2);
        return Math.abs(median) >= Math.toRadians(1.0) ? median : 0.0;
    }

    private static double[] coarseRotate(double x, double y, int coarseDeg) {
        switch (coarseDeg) {
            case 90:
                return new double[]{y, -x};
            case 180:
                return new double[]{-x, -y};
            case 270:
                return new double[]{-y, x};
            default:
                return new double[]{x, y};
        }
    }

    private static double[] transformPoint(double x, double y, int coarseDeg, double skewRad) {
        double[] c = coarseRotate(x, y, coarseDeg);
        if (skewRad == 0.0) {
            return c;
        }
        double cos = Math.cos(-skewRad);
        double sin = Math.sin(-skewRad);
        return new double[]{
                c[0] * cos - c[1] * sin,
                c[0] * sin + c[1] * cos
        };
    }

    private static List<List<Double>> transformBox(
            List<List<Double>> box, int coarseDeg, double skewRad, double minU, double minV) {
        if (!isValidBox(box)) {
            return box;
        }
        List<List<Double>> out = new ArrayList<List<Double>>(box.size());
        for (List<Double> pt : box) {
            double[] uv = transformPoint(pt.get(0), pt.get(1), coarseDeg, skewRad);
            out.add(Arrays.asList(uv[0] - minU, uv[1] - minV));
        }
        return out;
    }

    private static double computeLineBucketSize(List<OcrTextBlock> blocks) {
        List<Double> heights = new ArrayList<Double>();
        for (OcrTextBlock tb : blocks) {
            if (!isValidBox(tb.getBoundingBox())) {
                continue;
            }
            double[] r = toAxisRect(tb.getBoundingBox());
            double h = r[3] - r[1];
            if (h > 4.0) {
                heights.add(h);
            }
        }
        if (heights.isEmpty()) {
            return 12.0;
        }
        Collections.sort(heights);
        double med = heights.get(heights.size() / 2);
        return Math.max(8.0, med * 0.6);
    }

    private static boolean hasEnoughBoxes(List<OcrTextBlock> blocks) {
        int count = 0;
        for (OcrTextBlock tb : blocks) {
            if (isValidBox(tb.getBoundingBox())) {
                count++;
                if (count >= 2) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isValidBox(List<List<Double>> box) {
        if (box == null || box.size() < 4) {
            return false;
        }
        for (List<Double> pt : box) {
            if (pt == null || pt.size() < 2 || pt.get(0) == null || pt.get(1) == null) {
                return false;
            }
        }
        return true;
    }

    private static double[] toAxisRect(List<List<Double>> box) {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (List<Double> pt : box) {
            double x = pt.get(0), y = pt.get(1);
            if (x < minX) minX = x;
            if (y < minY) minY = y;
            if (x > maxX) maxX = x;
            if (y > maxY) maxY = y;
        }
        return new double[]{minX, minY, maxX, maxY};
    }

    private static double centerX(List<List<Double>> box) {
        double sum = 0.0;
        for (List<Double> pt : box) sum += pt.get(0);
        return sum / box.size();
    }

    private static double centerY(List<List<Double>> box) {
        double sum = 0.0;
        for (List<Double> pt : box) sum += pt.get(1);
        return sum / box.size();
    }

    private static double minX(List<List<Double>> box) {
        double min = Double.MAX_VALUE;
        for (List<Double> pt : box) {
            if (pt.get(0) < min) min = pt.get(0);
        }
        return min;
    }

    private static double mean(List<Double> vals) {
        if (vals.isEmpty()) return Double.NaN;
        double sum = 0.0;
        for (double v : vals) sum += v;
        return sum / vals.size();
    }

    private static boolean isTopAnchor(String upper) {
        return upper.contains("KAD PENGENALAN")
                || upper.contains("MYKAD")
                || upper.contains("PASSPORT")
                || upper.contains("REISEPASS")
                || upper.contains("REPUBLIC OF KOREA")
                || upper.contains("REPUBLIKA NG PILIPINAS")
                || upper.contains("REPUBLIC OF SINGAPORE");
    }

    private static boolean isBottomAnchor(String upper) {
        return upper.contains("WARGANEGARA")
                || "LELAKI".equals(upper)
                || "PEREMPUAN".equals(upper)
                || "ISLAM".equals(upper)
                || "BUDDHA".equals(upper)
                || "KRISTIAN".equals(upper)
                || "HINDU".equals(upper);
    }
}
