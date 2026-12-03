import com.ryujini.jiniphoto.retouch.RetouchPreset;
import com.ryujini.jiniphoto.retouch.RetouchSettings;
import com.ryujini.jiniphoto.retouch.SkinRetouch;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

/**
 * 지니포토 v1.1.5 피부 보정 **눈으로 확인하는 도구**.
 *
 * 앱과 똑같은 Kotlin 코드(SkinRetouch + RetouchPreset.BEAUTY_SELFIE)를 그대로 실행해서
 * 보정 전 / 보정 후 비교 이미지를 만듭니다. (JVM 에는 MediaPipe 가 없으므로 피부 마스크는
 * '얼굴 자리 타원 + 피부톤'으로 근사합니다)
 *
 * 사용법
 *   javac -cp <app kotlin-classes> -d out tools/retouch-check/RetouchCheck.java
 *   java  -cp out:<app kotlin-classes>:<kotlin-stdlib.jar> RetouchCheck <스크린샷> <출력.png>
 */
public final class RetouchCheck {

    // 스크린샷 안에서 사진 카드 영역 (945x2048 스크린샷 기준)
    private static final int PHOTO_LEFT = 123;
    private static final int PHOTO_TOP = 370;
    private static final int PHOTO_RIGHT = 822;
    private static final int PHOTO_BOTTOM = 1211;

    public static void main(String[] args) throws IOException {
        File sample = new File(args.length > 0
                ? args[0]
                : "attachments/2026-12-04/958-63695dcd680d47f59f2f8411bbb09207.jpg");
        File output = new File(args.length > 1
                ? args[1]
                : "downloads/jini-photo-v1.1.5-retouch-check.png");

        BufferedImage screenshot = ImageIO.read(sample);
        if (screenshot == null) throw new IOException("이미지를 읽지 못했습니다: " + sample);

        int width = PHOTO_RIGHT - PHOTO_LEFT;
        int height = PHOTO_BOTTOM - PHOTO_TOP;
        int[] before = screenshot.getRGB(PHOTO_LEFT, PHOTO_TOP, width, height, null, 0, width);

        float[] mask = faceSkinMask(width, height, before);
        RetouchSettings settings = RetouchPreset.BEAUTY_SELFIE.getSettings();
        int[] after = SkinRetouch.INSTANCE.apply(before, width, height, mask, settings);

        // v1.1.4 방식(균일 박스 블러에 최대 86% 덮기)도 같은 사진에 돌려서 나란히 보여 줍니다.
        int[] legacy = legacyRetouch(before, width, height, mask,
                0.86f, 0.78f, 1.22f, 0.007f, 0.028f);

        double detailBefore = gradientEnergy(before, width, height, mask);
        double detailAfter = gradientEnergy(after, width, height, mask);
        double detailLegacy = gradientEnergy(legacy, width, height, mask);
        double sharpBefore = highFrequencyStd(before, width, height, mask);
        double sharpAfter = highFrequencyStd(after, width, height, mask);
        double sharpLegacy = highFrequencyStd(legacy, width, height, mask);
        double blotchBefore = lowFrequencyStd(before, width, height, mask);
        double blotchAfter = lowFrequencyStd(after, width, height, mask);
        double blotchLegacy = lowFrequencyStd(legacy, width, height, mask);

        double detailRatio = detailAfter / Math.max(1e-6, detailBefore);
        double sharpRatio = sharpAfter / Math.max(1e-6, sharpBefore);
        double blotchRatio = blotchAfter / Math.max(1e-6, blotchBefore);
        double legacyDetail = detailLegacy / Math.max(1e-6, detailBefore);
        double legacySharp = sharpLegacy / Math.max(1e-6, sharpBefore);
        double legacyBlotch = blotchLegacy / Math.max(1e-6, blotchBefore);

        System.out.printf("사진 %dx%d · 마스크 평균 %.2f%n", width, height, average(mask));
        System.out.printf("v1.1.4(기존): 선명도 %.3f · 피부결 %.3f · 얼룩 %.3f%n",
                legacyDetail, legacySharp, legacyBlotch);
        System.out.printf("v1.1.5(수정): 선명도 %.3f · 피부결 %.3f · 얼룩 %.3f%n",
                detailRatio, sharpRatio, blotchRatio);
        System.out.printf("미리보기 프리셋 값: fineMix=%.2f broadMix=%.2f texture=%.2f%n",
                settings.getFineMix(), settings.getBroadMix(), settings.getHighFreqTextureGain());

        BufferedImage composed = compose(before, legacy, after, width, height,
                legacyDetail, legacySharp, detailRatio, sharpRatio, blotchRatio);
        output.getParentFile().mkdirs();
        ImageIO.write(composed, "png", output);
        System.out.println("비교 이미지: " + output.getAbsolutePath());

        boolean ok = detailRatio >= 0.90 && sharpRatio >= 0.90 && legacyDetail < 0.70;
        System.out.println(ok ? "RESULT: PASS" : "RESULT: FAIL");
        if (!ok) System.exit(3);
    }

    /**
     * v1.1.4 의 2단 주파수 합성 재현 ("고주파는 6~22%만 되살리고 86%를 블러로 덮음").
     * 같은 사진에 돌려서 기존 앱이 얼마나 뭉개졌는지 재는 용도입니다.
     */
    private static int[] legacyRetouch(
            int[] pixels, int width, int height, float[] mask,
            float fineMix, float broadMix, float textureGain, float fineRatio, float broadRatio) {
        int shortSide = Math.min(width, height);
        int fineRadius = Math.max(1, Math.round(shortSide * fineRatio));
        int broadRadius = Math.max(fineRadius, Math.round(shortSide * broadRatio));
        int[] fine = boxBlur(pixels, width, height, fineRadius);
        int[] broad = broadRadius == fineRadius ? fine : boxBlur(pixels, width, height, broadRadius);
        int[] out = new int[pixels.length];
        float gain = textureGain - 1f;
        for (int i = 0; i < pixels.length; i++) {
            float weight = Math.min(1f, Math.max(0f, mask[i]));
            if (weight <= 0.002f) {
                out[i] = pixels[i];
                continue;
            }
            float fineWeight = Math.min(1f, fineMix * weight);
            float broadWeight = Math.min(1f, broadMix * weight);
            int a = 0;
            int r = 0;
            int g = 0;
            int b = 0;
            int[][] channels = {{24, 0}, {16, 0}, {8, 0}, {0, 0}};
            for (int[] ch : channels) {
                int shift = ch[0];
                int original = (pixels[i] >> shift) & 0xFF;
                int fineChannel = (fine[i] >> shift) & 0xFF;
                int broadChannel = (broad[i] >> shift) & 0xFF;
                float lowFreq = fineChannel + (broadChannel - fineChannel) * broadWeight;
                float value = original + (lowFreq - original) * fineWeight;
                value += (original - broadChannel) * gain * weight;
                int clamped = Math.min(255, Math.max(0, Math.round(value)));
                if (shift == 24) a = clamped;
                else if (shift == 16) r = clamped;
                else if (shift == 8) g = clamped;
                else b = clamped;
            }
            out[i] = (a << 24) | (r << 16) | (g << 8) | b;
        }
        return out;
    }

    /** 정수 픽셀 배열의 박스 흐림(가로 → 세로). */
    private static int[] boxBlur(int[] pixels, int width, int height, int radius) {
        int r = Math.max(1, radius);
        int window = r * 2 + 1;
        int[] horizontal = new int[pixels.length];
        for (int y = 0; y < height; y++) {
            int row = y * width;
            int a = 0, red = 0, green = 0, blue = 0;
            for (int i = -r; i <= r; i++) {
                int px = pixels[row + clamp(i, 0, width - 1)];
                a += (px >> 24) & 0xFF;
                red += (px >> 16) & 0xFF;
                green += (px >> 8) & 0xFF;
                blue += px & 0xFF;
            }
            for (int x = 0; x < width; x++) {
                horizontal[row + x] = pack(a / window, red / window, green / window, blue / window);
                int outPx = pixels[row + clamp(x - r, 0, width - 1)];
                int inPx = pixels[row + clamp(x + r + 1, 0, width - 1)];
                a += ((inPx >> 24) & 0xFF) - ((outPx >> 24) & 0xFF);
                red += ((inPx >> 16) & 0xFF) - ((outPx >> 16) & 0xFF);
                green += ((inPx >> 8) & 0xFF) - ((outPx >> 8) & 0xFF);
                blue += (inPx & 0xFF) - (outPx & 0xFF);
            }
        }
        int[] out = new int[pixels.length];
        for (int x = 0; x < width; x++) {
            int a = 0, red = 0, green = 0, blue = 0;
            for (int i = -r; i <= r; i++) {
                int px = horizontal[clamp(i, 0, height - 1) * width + x];
                a += (px >> 24) & 0xFF;
                red += (px >> 16) & 0xFF;
                green += (px >> 8) & 0xFF;
                blue += px & 0xFF;
            }
            for (int y = 0; y < height; y++) {
                out[y * width + x] = pack(a / window, red / window, green / window, blue / window);
                int outPx = horizontal[clamp(y - r, 0, height - 1) * width + x];
                int inPx = horizontal[clamp(y + r + 1, 0, height - 1) * width + x];
                a += ((inPx >> 24) & 0xFF) - ((outPx >> 24) & 0xFF);
                red += ((inPx >> 16) & 0xFF) - ((outPx >> 16) & 0xFF);
                green += ((inPx >> 8) & 0xFF) - ((outPx >> 8) & 0xFF);
                blue += (inPx & 0xFF) - (outPx & 0xFF);
            }
        }
        return out;
    }

    private static int pack(int a, int r, int g, int b) {
        return (clamp(a, 0, 255) << 24) | (clamp(r, 0, 255) << 16) | (clamp(g, 0, 255) << 8) | clamp(b, 0, 255);
    }

    // --------------------------------------------------------------- 마스크

    private static float[] faceSkinMask(int width, int height, int[] pixels) {
        double cx = width * 0.58;
        double cy = height * 0.50;
        double rx = width * 0.30;
        double ry = height * 0.36;
        float[] mask = new float[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                double dx = (x - cx) / rx;
                double dy = (y - cy) / ry;
                double d = dx * dx + dy * dy;
                if (d >= 1.0) continue;
                double ellipse = Math.min(1.0, 1.0 - d);
                float feather = (float) Math.min(1.0, ellipse / 0.35);
                int argb = pixels[y * width + x];
                if (isSkin(argb)) mask[y * width + x] = feather;
            }
        }
        return blur(mask, width, height, Math.max(1, (int) (Math.min(width, height) * 0.012)));
    }

    private static boolean isSkin(int argb) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        double y = 0.299 * r + 0.587 * g + 0.114 * b;
        double cb = 128 - 0.168736 * r - 0.331264 * g + 0.5 * b;
        double cr = 128 + 0.5 * r - 0.418688 * g - 0.081312 * b;
        return y > 45 && cb >= 70 && cb <= 132 && cr >= 130 && cr <= 180;
    }

    /** 0~1 값 배열의 박스 흐림(가로 → 세로). */
    private static float[] blur(float[] values, int width, int height, int radius) {
        float[] horizontal = new float[values.length];
        int window = radius * 2 + 1;
        for (int y = 0; y < height; y++) {
            int row = y * width;
            float sum = 0;
            for (int i = -radius; i <= radius; i++) sum += values[row + clamp(i, 0, width - 1)];
            for (int x = 0; x < width; x++) {
                horizontal[row + x] = sum / window;
                sum += values[row + clamp(x + radius + 1, 0, width - 1)]
                        - values[row + clamp(x - radius, 0, width - 1)];
            }
        }
        float[] vertical = new float[values.length];
        for (int x = 0; x < width; x++) {
            float sum = 0;
            for (int i = -radius; i <= radius; i++) sum += horizontal[clamp(i, 0, height - 1) * width + x];
            for (int y = 0; y < height; y++) {
                vertical[y * width + x] = sum / window;
                sum += horizontal[clamp(y + radius + 1, 0, height - 1) * width + x]
                        - horizontal[clamp(y - radius, 0, height - 1) * width + x];
            }
        }
        return vertical;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    // --------------------------------------------------------------- 지표

    private static double gradientEnergy(int[] pixels, int width, int height, float[] mask) {
        double sum = 0;
        int count = 0;
        for (int y = 1; y < height - 1; y++) {
            for (int x = 1; x < width - 1; x++) {
                int i = y * width + x;
                if (mask[i] < 0.5f) continue;
                double v = luma(pixels[i]);
                sum += Math.abs(v - luma(pixels[i + 1])) + Math.abs(v - luma(pixels[i + width]));
                count++;
            }
        }
        return count == 0 ? 0 : sum / count;
    }

    private static double highFrequencyStd(int[] pixels, int width, int height, float[] mask) {
        double sum = 0;
        double sumSq = 0;
        int count = 0;
        for (int y = 1; y < height - 1; y++) {
            for (int x = 1; x < width - 1; x++) {
                int i = y * width + x;
                if (mask[i] < 0.5f) continue;
                double around = 0;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) around += luma(pixels[(y + dy) * width + (x + dx)]);
                double detail = luma(pixels[i]) - around / 9.0;
                sum += detail;
                sumSq += detail * detail;
                count++;
            }
        }
        return std(sum, sumSq, count);
    }

    private static double lowFrequencyStd(int[] pixels, int width, int height, float[] mask) {
        int r = 7;
        double sum = 0;
        double sumSq = 0;
        int count = 0;
        for (int y = r; y < height - r; y += 2) {
            for (int x = r; x < width - r; x += 2) {
                int i = y * width + x;
                if (mask[i] < 0.5f) continue;
                double around = 0;
                int n = 0;
                for (int dy = -r; dy <= r; dy += 2)
                    for (int dx = -r; dx <= r; dx += 2) {
                        around += luma(pixels[(y + dy) * width + (x + dx)]);
                        n++;
                    }
                double value = around / n;
                sum += value;
                sumSq += value * value;
                count++;
            }
        }
        return std(sum, sumSq, count);
    }

    private static double std(double sum, double sumSq, int count) {
        if (count == 0) return 0;
        double mean = sum / count;
        return Math.sqrt(Math.max(0, sumSq / count - mean * mean));
    }

    private static double luma(int argb) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        return 0.299 * r + 0.587 * g + 0.114 * b;
    }

    private static double average(float[] values) {
        double sum = 0;
        for (float v : values) sum += v;
        return values.length == 0 ? 0 : sum / values.length;
    }

    // --------------------------------------------------------------- 이미지

    private static BufferedImage compose(
            int[] before, int[] legacy, int[] after, int width, int height,
            double legacyDetail, double legacySharp,
            double detailRatio, double sharpRatio, double blotchRatio) {
        int panelW = 620;
        int panelH = (int) Math.round((double) panelW * height / width);
        int margin = 24;
        int header = 74;
        int footer = 120;
        int gap = 20;

        int zoomX = (int) (width * 0.28);
        int zoomY = (int) (height * 0.52);
        int zoomW = (int) (width * 0.46);
        int zoomH = (int) (height * 0.36);
        int zoomPanelH = (int) Math.round((double) panelW * zoomH / zoomW);

        int totalW = margin * 2 + panelW * 3 + gap * 2;
        int totalH = header + panelH + gap + zoomPanelH + footer + margin;
        BufferedImage image = new BufferedImage(totalW, totalH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new Color(18, 18, 22));
        g.fillRect(0, 0, totalW, totalH);

        BufferedImage beforeImage = toImage(before, width, height);
        BufferedImage legacyImage = toImage(legacy, width, height);
        BufferedImage afterImage = toImage(after, width, height);

        g.setColor(Color.WHITE);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 30));
        g.drawString("Jini Photo v1.1.5 - skin retouch (BEAUTY SELFIE)", margin, 46);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 18));
        g.setColor(new Color(180, 180, 190));
        g.drawString("BEFORE = user's photo   /   v1.1.4 = old blurry result   /   v1.1.5 = fixed",
                margin, 66);

        int x0 = margin;
        int x1 = margin + panelW + gap;
        int x2 = margin + (panelW + gap) * 2;
        panel(g, beforeImage, x0, header, panelW, panelH);
        panel(g, legacyImage, x1, header, panelW, panelH);
        panel(g, afterImage, x2, header, panelW, panelH);
        label(g, "BEFORE", x0 + 12, header + 30);
        label(g, "v1.1.4 (old)", x1 + 12, header + 30);
        label(g, "v1.1.5 (fixed)", x2 + 12, header + 30);

        int zoomTop = header + panelH + gap;
        panel(g, beforeImage.getSubimage(zoomX, zoomY, zoomW, zoomH), x0, zoomTop, panelW, zoomPanelH);
        panel(g, legacyImage.getSubimage(zoomX, zoomY, zoomW, zoomH), x1, zoomTop, panelW, zoomPanelH);
        panel(g, afterImage.getSubimage(zoomX, zoomY, zoomW, zoomH), x2, zoomTop, panelW, zoomPanelH);
        label(g, "BEFORE x2", x0 + 12, zoomTop + 30);
        label(g, "v1.1.4 x2", x1 + 12, zoomTop + 30);
        label(g, "v1.1.5 x2", x2 + 12, zoomTop + 30);

        int footerY = zoomTop + zoomPanelH + 34;
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 19));
        g.setColor(new Color(230, 150, 150));
        g.drawString(String.format("v1.1.4 : sharpness %.0f%%  /  pore texture %.0f%%",
                legacyDetail * 100, legacySharp * 100), x0, footerY + 20);
        g.setColor(new Color(150, 220, 170));
        g.drawString(String.format("v1.1.5 : sharpness %.0f%%  /  pore texture %.0f%%  /  blotch %.0f%%",
                detailRatio * 100, sharpRatio * 100, blotchRatio * 100), x2, footerY + 20);
        g.setColor(new Color(150, 150, 160));
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 15));
        g.drawString("Beard, jaw line and eye corners stay sharp in v1.1.5. Skin mask approximated (ellipse + skin tone).",
                margin, footerY + 52);
        g.dispose();
        return image;
    }

    private static void panel(Graphics2D g, BufferedImage panel, int x, int y, int w, int h) {
        g.drawImage(panel, x, y, w, h, null);
        g.setColor(new Color(70, 70, 80));
        g.setStroke(new BasicStroke(2f));
        g.drawRect(x, y, w, h);
    }

    private static void label(Graphics2D g, String text, int x, int y) {
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 20));
        int pad = 8;
        int w = g.getFontMetrics().stringWidth(text);
        int h = g.getFontMetrics().getHeight();
        g.setColor(new Color(0, 0, 0, 170));
        g.fillRoundRect(x - pad, y - g.getFontMetrics().getAscent() - pad + 4, w + pad * 2, h + 4, 10, 10);
        g.setColor(Color.WHITE);
        g.drawString(text, x, y);
    }

    private static BufferedImage toImage(int[] pixels, int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, width, height, pixels, 0, width);
        return image;
    }
}
