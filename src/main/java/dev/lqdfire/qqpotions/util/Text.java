package dev.lqdfire.qqpotions.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.util.ArrayList;
import java.util.List;

/**
 * Unified text parser for config strings.
 *
 * <p>All of these can be mixed in one string:</p>
 * <ul>
 *   <li>legacy codes: {@code &c}, {@code &l}, {@code &r}, ...</li>
 *   <li>legacy hex: {@code &#RRGGBB} and {@code &x&R&R&G&G&B&B}</li>
 *   <li>MiniMessage: {@code <red>}, {@code <bold>}, {@code <#RRGGBB>}, {@code <gradient:...>}</li>
 * </ul>
 *
 * <p>Item names and lore are never italic by default (Minecraft's item style is
 * italic); an explicit {@code <italic>} or {@code &o} still works.</p>
 */
public final class Text {

    private static final MiniMessage MINI = MiniMessage.builder()
            // Unclosed tags are tolerated instead of failing the whole message.
            .strict(false)
            .build();

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    private Text() {
    }

    public static Component component(final String text) {
        final String input = text == null ? "" : text;
        final String converted = legacyToMiniMessage(input);

        // Fast and safe path: plain legacy text never goes through MiniMessage,
        // so a literal '<' in a message cannot break it.
        if (converted.indexOf('<') < 0) {
            return straight(LEGACY.deserialize(input));
        }

        try {
            return straight(MINI.deserialize(converted));
        } catch (final RuntimeException exception) {
            // A stray '<' (for example "worth < 100") must not eat the message.
            return straight(LEGACY.deserialize(input));
        }
    }

    public static String plain(final String text) {
        return PlainTextComponentSerializer.plainText().serialize(component(text));
    }

    /**
     * Turns Minecraft's default italic item style off, but keeps an explicit
     * {@code <italic>} / {@code &o} request intact.
     */
    private static Component straight(final Component component) {
        return straight(component, TextDecoration.State.NOT_SET);
    }

    private static Component straight(final Component component, final TextDecoration.State inheritedItalic) {
        final TextDecoration.State ownItalic = component.style().decoration(TextDecoration.ITALIC);
        // NOT_SET inherits; TRUE/FALSE set by the text itself always win.
        final TextDecoration.State effectiveItalic = ownItalic == TextDecoration.State.NOT_SET
                ? inheritedItalic
                : ownItalic;

        Component result = component;
        if (effectiveItalic != TextDecoration.State.TRUE) {
            result = result.decoration(TextDecoration.ITALIC, false);
        }
        final List<Component> children = component.children();
        if (!children.isEmpty()) {
            final List<Component> mapped = new ArrayList<>(children.size());
            for (final Component child : children) {
                mapped.add(straight(child, effectiveItalic));
            }
            result = result.children(mapped);
        }
        return result;
    }

    /**
     * Converts legacy formatting into MiniMessage so both syntaxes can be mixed
     * freely and a single parser handles colours, hex and formats.
     */
    private static String legacyToMiniMessage(final String input) {
        final StringBuilder out = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            final char current = input.charAt(i);
            if (current != '&' || i + 1 >= input.length()) {
                out.append(current);
                continue;
            }

            final char next = input.charAt(i + 1);
            if (next == '#') {
                // &#RRGGBB
                if (i + 7 < input.length() && isHex(input, i + 2, 6)) {
                    out.append("<#").append(input, i + 2, i + 8).append('>');
                    i += 7;
                    continue;
                }
                out.append(current);
                continue;
            }
            if (next == 'x' || next == 'X') {
                // &x&R&R&G&G&B&B
                if (i + 13 < input.length()) {
                    final StringBuilder hex = new StringBuilder(6);
                    boolean valid = true;
                    for (int digit = 0; digit < 6; digit++) {
                        final int marker = i + 2 + digit * 2;
                        final int value = marker + 1;
                        if (input.charAt(marker) != '&' || !isHex(input.charAt(value))) {
                            valid = false;
                            break;
                        }
                        hex.append(input.charAt(value));
                    }
                    if (valid) {
                        out.append("<#").append(hex).append('>');
                        i += 13;
                        continue;
                    }
                }
                out.append(current);
                continue;
            }

            final String tag = legacyTag(next);
            if (tag != null) {
                out.append('<').append(tag).append('>');
                i++;
                continue;
            }
            out.append(current);
        }
        return out.toString();
    }

    private static String legacyTag(final char code) {
        return switch (Character.toLowerCase(code)) {
            case '0' -> "black";
            case '1' -> "dark_blue";
            case '2' -> "dark_green";
            case '3' -> "dark_aqua";
            case '4' -> "dark_red";
            case '5' -> "dark_purple";
            case '6' -> "gold";
            case '7' -> "gray";
            case '8' -> "dark_gray";
            case '9' -> "blue";
            case 'a' -> "green";
            case 'b' -> "aqua";
            case 'c' -> "red";
            case 'd' -> "light_purple";
            case 'e' -> "yellow";
            case 'f' -> "white";
            case 'k' -> "obfuscated";
            case 'l' -> "bold";
            case 'm' -> "strikethrough";
            case 'n' -> "underlined";
            case 'o' -> "italic";
            case 'r' -> "reset";
            default -> null;
        };
    }

    private static boolean isHex(final CharSequence input, final int start, final int length) {
        if (start < 0 || start + length > input.length()) {
            return false;
        }
        for (int i = start; i < start + length; i++) {
            if (!isHex(input.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isHex(final char character) {
        return (character >= '0' && character <= '9')
                || (character >= 'a' && character <= 'f')
                || (character >= 'A' && character <= 'F');
    }
}
