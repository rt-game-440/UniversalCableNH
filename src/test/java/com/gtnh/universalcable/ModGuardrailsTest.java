package com.gtnh.universalcable;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 仓库确定性机械护栏测试：在编译期无法发现的 Forge 1.7.10 运行时陷阱与资源一致性问题上提前熔断。
 */
public class ModGuardrailsTest {

    private static final Pattern ON_ITEM_USE_FIRST = Pattern
        .compile("boolean\\s+onItemUseFirst\\s*\\([^)]*\\)\\s*\\{");
    private static final Pattern CLIENT_SHORT_CIRCUIT_TRUE = Pattern
        .compile("if\\s*\\(\\s*world\\.isRemote\\s*\\)\\s*\\{?\\s*return\\s+true\\s*;");
    private static final Pattern CLIENT_RETURN_FALSE = Pattern
        .compile("if\\s*\\(\\s*world\\.isRemote\\s*\\)\\s*\\{?\\s*return\\s+false\\s*;");

    @Test
    @DisplayName("Forge 1.7.10 护栏：Item.onItemUseFirst 在客户端必须返回 false，严禁短路吞掉发包")
    void testOnItemUseFirstDoesNotShortCircuitOnClient() throws IOException {
        Path srcRoot = Paths.get("src/main/java");
        assertTrue(Files.isDirectory(srcRoot), "未找到源码目录: " + srcRoot.toAbsolutePath());

        List<String> violations = new ArrayList<>();
        int checkedMethods = 0;

        try (Stream<Path> walk = Files.walk(srcRoot)) {
            List<Path> javaFiles = walk.filter(p -> p.toString().endsWith(".java")).collect(Collectors.toList());
            for (Path file : javaFiles) {
                String content = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                Matcher m = ON_ITEM_USE_FIRST.matcher(content);
                while (m.find()) {
                    checkedMethods++;
                    String body = extractMethodBody(content, m.end() - 1);
                    if (CLIENT_SHORT_CIRCUIT_TRUE.matcher(body).find()) {
                        violations.add(file + ": onItemUseFirst 在 world.isRemote==true 时返回了 true（会短路跳过发包到服务端）");
                    } else if (!CLIENT_RETURN_FALSE.matcher(body).find()) {
                        violations.add(file + ": onItemUseFirst 未显式在 world.isRemote==true 时返回 false");
                    }
                }
            }
        }

        assertTrue(checkedMethods >= 2, "预期至少检查到 2 个 onItemUseFirst 实现，实际 " + checkedMethods);
        assertTrue(violations.isEmpty(), "检测到 Forge 1.7.10 onItemUseFirst 客户端短路违规:\n" + String.join("\n", violations));
    }

    @Test
    @DisplayName("本地化护栏：zh_CN.lang 与 en_US.lang 必须包含完全一致的 key 集合")
    void testLangKeysStayInSync() throws IOException {
        Path zh = Paths.get("src/main/resources/assets/gtnhuniversalcable/lang/zh_CN.lang");
        Path en = Paths.get("src/main/resources/assets/gtnhuniversalcable/lang/en_US.lang");

        Set<String> zhKeys = readLangKeys(zh);
        Set<String> enKeys = readLangKeys(en);

        Set<String> missingInEn = new LinkedHashSet<>(zhKeys);
        missingInEn.removeAll(enKeys);
        Set<String> missingInZh = new LinkedHashSet<>(enKeys);
        missingInZh.removeAll(zhKeys);

        assertTrue(missingInEn.isEmpty(), "en_US.lang 缺失 key: " + missingInEn);
        assertTrue(missingInZh.isEmpty(), "zh_CN.lang 缺失 key: " + missingInZh);
    }

    private static Set<String> readLangKeys(Path path) throws IOException {
        Set<String> keys = new LinkedHashSet<>();
        for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
            int eq = trimmed.indexOf('=');
            if (eq > 0) {
                keys.add(trimmed.substring(0, eq).trim());
            }
        }
        return keys;
    }

    private static String extractMethodBody(String source, int openBraceIdx) {
        int depth = 0;
        for (int i = openBraceIdx; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') depth++;
            else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(openBraceIdx, i + 1);
                }
            }
        }
        return source.substring(openBraceIdx);
    }
}
