package com.uti.fantasybaseball.player;

import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
class PlayerService {
    private final PlayerRepository repository;
    private final PlayerAssetRepository assets;

    Result list(String query, int page, int size) {
        String pattern = "%" + query.strip().toLowerCase(java.util.Locale.ROOT)
            .replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        var players = repository.search(pattern, PageRequest.of(page, size));
        var ids = players.getContent().stream().map(Player::getId).toList();
        var byPlayer = ids.isEmpty() ? java.util.Map.<UUID, List<PlayerAsset>>of() :
            assets.findByPlayerIdInOrderByRole(ids).stream()
                .collect(java.util.stream.Collectors.groupingBy(asset -> asset.getPlayer().getId()));
        var content = players.stream().map(player -> new View(player.getId(), player.getDisplayName(),
            player.getMlbId(), byPlayer.getOrDefault(player.getId(), List.of()).stream()
                .map(asset -> new Asset(asset.getId(), asset.getRole())).toList())).toList();
        return new Result(content, page, size, players.getTotalElements());
    }

    record View(UUID id, String displayName, Long mlbId, List<Asset> assets) {}
    record Asset(UUID id, String role) {}
    record Result(List<View> players, int page, int size, long total) {}
}
