package com.company.catalogsync.enums;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** The Java enum and the reason_code rows of all migrations must list the same codes. */
class ReasonCodeSeedTest {

    @Test
    void enumMatchesSeedFile() throws Exception {
        StringBuilder sql = new StringBuilder();
        try (var files = Files.newDirectoryStream(Path.of("db/migration"), "V*.sql")) {
            for (Path f : files) {
                sql.append(Files.readString(f)).append('\n');
            }
        }
        Matcher m = Pattern.compile("^\\s*\\('([FR]-[A-Z0-9-]+)'\\s*,\\s*'(FILE|RECORD)'", Pattern.MULTILINE).matcher(sql);
        Set<String> seeded = new java.util.HashSet<>();
        while (m.find()) {
            seeded.add(m.group(1) + ":" + m.group(2));
        }
        Set<String> inJava = Arrays.stream(ReasonCode.values())
                .map(r -> r.code() + ":" + r.level().dbValue()).collect(Collectors.toSet());
        assertThat(seeded).containsExactlyInAnyOrderElementsOf(inJava);
    }
}
