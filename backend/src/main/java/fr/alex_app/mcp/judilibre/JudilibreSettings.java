package fr.alex_app.mcp.judilibre;

import java.nio.file.Path;

/**
 * Réglages de l'importeur JUDILIBRE (docs/JUDILIBRE-importer-plan.md, tableau des défauts ; application.yml,
 * {@code alex.alex_mcp.judilibre.import.*}).
 *
 * @param rps              débit maximal de l'importeur, appels par seconde (16/s restent au proxy)
 * @param concurrency      requêtes /scan simultanées
 * @param dailyCalls       budget propre de l'import complet, appels par jour UTC
 * @param dailyBytes       budget propre de l'import complet, octets par jour UTC (0 : sans borne)
 * @param deltaDailyCalls  budget propre du delta et des contrôles, appels par jour UTC
 * @param reserve          sous ce reste journalier annoncé par PISTE, l'import complet se met en pause
 * @param archiveDir       racine des archives NDJSON.gz de rejeu
 * @param index            construire et tenir à jour l'index ES JUDILIBRE (phase B2 ; faux en phase A)
 * @param countToBeDeleted compter les décisions to_be_deleted dans les comptes comparés à /stats
 */
public record JudilibreSettings(double rps, int concurrency, long dailyCalls, long dailyBytes, long deltaDailyCalls,
        long reserve, Path archiveDir, boolean index, boolean countToBeDeleted) {

    public JudilibreSettings {
        if (rps <= 0 || concurrency < 1) {
            throw new IllegalArgumentException("rps > 0 et concurrency >= 1 requis");
        }
    }

    /** Le budget en appels de la commande. */
    public long dailyCalls(Scope scope) {
        return scope == Scope.FULL ? dailyCalls : deltaDailyCalls;
    }

    /** Le budget en octets de la commande (0 : sans borne ; le delta n'en a pas). */
    public long dailyBytes(Scope scope) {
        return scope == Scope.FULL ? dailyBytes : 0;
    }
}
