package com.uti.fantasybaseball.importing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

class FantraxRosterExportTest {
    @TempDir Path directory;
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void preservesTimeAndTwoWayAssetIdentifiers() throws Exception {
        var source = export(30);
        var first = read(source);
        var repeated = read(source);
        assertThat(first.contentHash()).isEqualTo(repeated.contentHash());
        var team = first.teams().getFirst();
        assertThat(team.name()).isEqualTo("BTA Boyz");
        assertThat(team.mapping().fantraxTeamId()).isEqualTo("team123");
        assertThat(first.observedAt()).isEqualTo(Instant.parse("2026-11-15T23:00:00Z"));
        assertThat(team.entries().subList(0, 2)).extracting(RosterImportInput.Entry::fantraxId)
            .containsExactly("asset0", "asset1");
        assertThat(team.entries().subList(0, 2)).extracting(RosterImportInput.Entry::role)
            .containsExactly("HITTER", "PITCHER");
        assertThat(team.entries().subList(0, 2)).extracting(RosterImportInput.Entry::mlbId)
            .containsExactly(660271L, 660271L);
    }

    @Test
    void rejectsWrongSeasonMissingCoverageAndTruncatedRosters() {
        assertThatIllegalArgumentException().isThrownBy(() -> read(export(30).put("season", 2026)))
            .withMessageContaining("season mismatch");
        var wrongTeam = export(30);
        ((ObjectNode) wrongTeam.path("teams").get(0)).put("teamId", "unknown");
        assertThatIllegalArgumentException().isThrownBy(() -> read(wrongTeam)).withMessageContaining("Unknown");
        assertThatIllegalArgumentException().isThrownBy(() -> read(export(29))).withMessageContaining("short roster");
    }

    private RosterImportInput read(ObjectNode source) throws Exception {
        var manifest = new RosterImportInput.Manifest("uti", "UTI", 2027, "PLANNED", "league123",
            Map.of("BTA Boyz", new RosterImportInput.TeamMapping("bta-boyz", "bta-boyz", "team123", 40)), Map.of());
        return RosterImportInput.read(Files.write(directory.resolve("rosters.json"), json.writeValueAsBytes(source)),
            Files.write(directory.resolve("manifest.json"), json.writeValueAsBytes(manifest)));
    }

    private ObjectNode export(int count) {
        var source = json.createObjectNode().put("format", "fantrax-rosters").put("version", 1)
            .put("season", 2027).put("leagueId", "league123").put("observedAt", "2026-11-15T23:00:00Z");
        var rows = source.putArray("teams").addObject().put("teamId", "team123").put("name", "BTA New Name")
            .putArray("entries");
        for (int i = 0; i < count; i++) {
            String name = i == 0 ? "Shohei Ohtani-H" : i == 1 ? "Shohei Ohtani-P" : "Player " + i;
            String slot = i == 1 ? "SP" : "UT";
            rows.addObject().put("name", name).put("fantraxId", "asset" + i).put("mlbId", i < 2 ? 660271L : i)
                .put("mlbTeam", "LAD").put("slot", slot).put("position", slot).put("status", "ACTIVE");
        }
        return source;
    }
}
