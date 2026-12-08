package com.uti.fantasybaseball.roster;

import com.uti.fantasybaseball.team.SeasonTeamRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
class RosterService {
    private final SeasonTeamRepository teams;
    private final RosterSnapshotRepository snapshots;
    private final RosterEntryRepository entries;
    private final JdbcClient jdbc;

    View get(UUID teamId, Integer season, LocalDate asOf) {
        var team = teams.findById(teamId)
            .filter(candidate -> season == null || candidate.getSeason().getYear() == season)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Season team not found"));
        UUID seasonId = team.getSeason().getId();
        var observation = asOf == null
            ? snapshots.findFirstBySeasonIdOrderByObservedOnDescImportedAtDescIdDesc(seasonId)
            : snapshots.findFirstBySeasonIdAndObservedOnLessThanEqualOrderByObservedOnDescImportedAtDescIdDesc(seasonId, asOf);
        var snapshot = observation
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Roster observation not found"));
        String teamName = jdbc.sql("""
            SELECT source_team_name FROM roster_snapshot_team WHERE snapshot_id = ? AND season_team_id = ?
            """).params(snapshot.getId(), teamId).query(String.class).optional()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Team was not covered by the roster observation"));
        var rows = entries.findBySnapshotIdAndSeasonTeamIdOrderByDisplayOrder(snapshot.getId(), teamId);
        var fantraxIds = new HashMap<UUID, List<String>>();
        jdbc.sql("""
            SELECT i.asset_id, i.external_id
            FROM roster_entry e JOIN player_asset_identifier i ON e.asset_id = i.asset_id
            WHERE e.snapshot_id = ? AND e.season_team_id = ? AND i.source_system = 'FANTRAX'
            ORDER BY i.external_id
            """).params(snapshot.getId(), teamId).query((RowCallbackHandler) rs ->
                fantraxIds.computeIfAbsent(rs.getObject("asset_id", UUID.class), key -> new ArrayList<>())
                    .add(rs.getString("external_id")));
        var roster = rows.stream().map(row -> entry(row, fantraxIds.getOrDefault(row.getAsset().getId(), List.of())))
            .toList();
        return new View(teamId, teamName, team.getSeason().getYear(), snapshot.getId(), snapshot.getObservedOn(),
            snapshot.getImportedAt(), snapshot.getSourceSystem(), roster);
    }

    private Entry entry(RosterEntry entry, List<String> fantraxIds) {
        var asset = entry.getAsset();
        var player = asset.getPlayer();
        return new Entry(player.getId(), asset.getId(), asset.getRole(), fantraxIds, player.getMlbId(),
            entry.getSourceName(), entry.getSlot(), entry.getStatus(), entry.getMlbTeam(),
            entry.getPosition(), entry.getDisplayOrder());
    }

    record View(UUID teamId, String teamName, int season, UUID snapshotId, LocalDate observedOn, Instant importedAt,
                String sourceSystem, List<Entry> entries) {}
    record Entry(UUID playerId, UUID assetId, String role, List<String> fantraxPlayerIds, Long mlbId,
                 String name, String slot, String status, String mlbTeam, String position, int displayOrder) {}
}
