package com.galactique.gestionecole.tuition.infrastructure.persistence;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Découpe les listes d'identifiants : le nombre de paramètres d'une requête est limité par les pilotes. */
final class IdBatches {
    private static final int SIZE = 1000;
    private IdBatches() { }
    static List<List<UUID>> of(Collection<UUID> ids) {
        var distinct = ids.stream().distinct().toList();
        List<List<UUID>> result = new ArrayList<>();
        for (int start = 0; start < distinct.size(); start += SIZE) {
            result.add(distinct.subList(start, Math.min(start + SIZE, distinct.size())));
        }
        return result;
    }
}
