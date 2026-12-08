package com.uti.fantasybaseball.importing;

import static org.assertj.core.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RosterImportInputTest {
    @TempDir Path directory;

    @Test
    void validatesCompleteRosterAndSeparatesTwoWayRoles() throws IOException {
        var input = read(directory, 2027, "2026-11-13", 1, 660271L, "pitcher-1");
        assertThat(input.unresolved()).isEmpty();
        assertThat(input.teams().stream().flatMap(team -> team.entries().stream()))
            .extracting(RosterImportInput.Entry::role).containsExactly("HITTER", "PITCHER");
    }

    @Test
    void rejectsIncompleteSnapshot() {
        assertThatThrownBy(() -> read(directory, 2027, "2026-11-13", 2, 660271L, "pitcher-1"))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Incomplete snapshot");
    }

    @Test
    void reportsMissingIdsWithoutInferringFromNames() throws IOException {
        var input = read(directory, 2027, "2026-11-13", 1, null, null);
        assertThat(input.unresolved()).containsExactly("B/Ohtani-P: no MLB or Fantrax ID");
    }

    static RosterImportInput read(Path directory, int year, String date, int expected, Long pitchingMlbId,
                                  String pitchingFantraxId) throws IOException {
        var roster = Files.writeString(directory.resolve("rosters.js"), """
            // Generated fixture
            window.UTI_ROSTERS = {"updated":"%s","teams":{
              "A":[["UT","ACTIVE","Ohtani-H","LAD","DH",660271]],
              "B":[["SP","RESERVE","Ohtani-P","LAD","SP",%s]]}};
            """.formatted(date, pitchingMlbId));
        String pitchingMapping = pitchingFantraxId == null ? "" : ",\"B/Ohtani-P\":\"" + pitchingFantraxId + "\"";
        var manifest = Files.writeString(directory.resolve("manifest.json"), """
            {"league":"uti","leagueName":"UTI Fantasy Baseball","season":%d,"seasonStatus":"PLANNED",
             "fantraxLeagueId":"league-%d","teams":{
               "A":{"franchise":"a","legacySlug":"a","fantraxTeamId":"team-a","expectedEntries":%d},
               "B":{"franchise":"b","legacySlug":"b","fantraxTeamId":"team-b","expectedEntries":1}},
             "fantraxPlayerIds":{"A/Ohtani-H":"hitter-1"%s}}
            """.formatted(year, year, expected, pitchingMapping));
        return RosterImportInput.read(roster, manifest);
    }
}
