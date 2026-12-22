package sfmod.etbw2.narrative.cutscene;

/**
 * 字幕自动换行工具（v1.6.0）。
 *
 * <p>后端 cinematic_subtitles 在 {@code SubtitleRenderer.renderLines} 中按 {@code \n} 将单条
 * 字幕文本拆成多行并纵向堆叠，因此「自动换行」即：在不超出 {@link #DIALOGUE_MAX} 字符（码点）上限的
 * 前提下，于<b>自然断点</b>（CJK 句读 {@code 。！？；：，、——} 或拉丁空格 / 标点）之后插入 {@code \n}，
 * 让过长的台词自然分段、不再超出屏宽。</p>
 *
 * <p><b>不硬截断</b>：若一段内找不到断点（如连续无标点长串），才退而在上限处断开；
 * 断点计算基于码点，绝不会切断代理对（emoji / 生僻字）。已存在的作者换行 {@code \n} 会被保留。</p>
 */
public final class SubtitleWrap {

    private SubtitleWrap() {
    }

    /** 对话层换行阈值（字符数）。9px 字幕居中于屏幕底部，约 30 字即可稳定不超出 16:9 / 21:9 屏宽。 */
    public static final int DIALOGUE_MAX = 30;

    /** 使用默认对话阈值换行。 */
    public static String wrap(String text) {
        return wrap(text, DIALOGUE_MAX);
    }

    /** 在 maxChars 字符内、于自然断点处换行；空串 / 非法阈值原样返回。 */
    public static String wrap(String text, int maxChars) {
        if (text == null || text.isEmpty() || maxChars <= 0) {
            return text;
        }
        // 先按文本已有的 \n 分段，保留作者换行
        String[] paras = text.split("\n", -1);
        StringBuilder out = new StringBuilder();
        for (int p = 0; p < paras.length; p++) {
            if (p > 0) {
                out.append('\n');
            }
            wrapParagraph(paras[p], maxChars, out);
        }
        return out.toString();
    }

    private static void wrapParagraph(String para, int max, StringBuilder out) {
        int len = para.codePointCount(0, para.length());
        if (len <= max) {
            out.append(para);
            return;
        }
        int start = 0;
        while (start < len) {
            int end = Math.min(start + max, len);
            if (end < len) {
                int cut = lastBreak(para, start, end);
                if (cut > start) {
                    end = cut; // 退到最后一个自然断点之后断开
                }
            }
            if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') {
                out.append('\n');
            }
            int charStart = para.offsetByCodePoints(0, start);
            int charEnd = para.offsetByCodePoints(0, end);
            out.append(para, charStart, charEnd);
            start = end;
        }
    }

    /** 在 [start, limit) 码点区间内从后往前找最后一个断点，返回断点之后（下一段起点）的码点位置。 */
    private static int lastBreak(String s, int start, int limit) {
        for (int i = limit - 1; i > start; i--) {
            int cp = s.codePointAt(s.offsetByCodePoints(0, i));
            if (isBreak(cp)) {
                return i + 1;
            }
        }
        return -1;
    }

    private static boolean isBreak(int cp) {
        return cp == ' '
                || cp == '，' || cp == '、' || cp == '；' || cp == '：'
                || cp == '。' || cp == '！' || cp == '？' || cp == '—'
                || cp == ',' || cp == ';' || cp == ':' || cp == '.' || cp == '!' || cp == '?';
    }
}
