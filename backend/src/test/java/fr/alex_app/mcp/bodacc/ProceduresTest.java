package fr.alex_app.mcp.bodacc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import fr.alex_app.mcp.bodacc.Procedures.Nature;

/** Natures normalisées : libellés DILA et formules des tribunaux judiciaires relevés dans l'open data. */
class ProceduresTest {

    private static Nature n(String nature, String texte) {
        return Procedures.classer("collective", nature, texte);
    }

    private static Nature autre(String texte) {
        return n("Autre jugement et ordonnance", texte);
    }

    @Test
    void libellesDila() {
        assertEquals(Nature.CLOTURE_INSUFFISANCE_ACTIF, n("Jugement de clôture pour insuffisance d'actif", ""));
        assertEquals(Nature.OUVERTURE_LJ, n("Jugement d'ouverture de liquidation judiciaire", ""));
        assertEquals(Nature.ETAT_CREANCES, n("Dépôt de l'état des créances", ""));
        assertEquals(Nature.OUVERTURE_RJ, n("Jugement d'ouverture d'une procédure de redressement judiciaire", ""));
        assertEquals(Nature.CONVERSION_LJ, n("Jugement de conversion en liquidation judiciaire", ""));
        assertEquals(Nature.ETAT_CREANCES, n("Liste des créances nées après le jugement d'ouverture d'une procédure de "
                + "liquidation judiciaire", ""));
        assertEquals(Nature.PLAN_REDRESSEMENT, n("Jugement de plan de redressement", ""));
        assertEquals(Nature.SANCTION, n("Jugement d'interdiction de gérer", ""));
        assertEquals(Nature.SANCTION, n("Jugement de faillite personnelle", ""));
        assertEquals(Nature.CONVERSION_LJ, n("Jugement prononçant la résolution du plan de redressement et la "
                + "liquidation judiciaire", ""));
        assertEquals(Nature.OUVERTURE_SAUVEGARDE, n("Jugement d'ouverture d'une procédure de sauvegarde", ""));
        assertEquals(Nature.CLOTURE_EXTINCTION_PASSIF, n("Jugement de clôture pour extinction du passif", ""));
        assertEquals(Nature.PLAN_SAUVEGARDE, n("Jugement arrêtant le plan de sauvegarde", ""));
        assertEquals(Nature.PLAN_CESSION, n("Jugement arrêtant un plan de cession", ""));
        assertEquals(Nature.CLOTURE_AUTRE, n("Jugement mettant fin à la procédure de redressement judiciaire", ""));
        assertEquals(Nature.CONVERSION_RJ, n("Jugement de conversion en redressement judiciaire de la procédure de "
                + "sauvegarde", ""));
        assertEquals(Nature.EXTENSION, n("Jugement d'extension de liquidation judiciaire", ""));
        assertEquals(Nature.CONVERSION_RJ, n("Jugement prononçant la résolution du plan de sauvegarde et le "
                + "redressement judiciaire", ""));
        assertEquals(Nature.CLOTURE_AUTRE, n("Jugement de clôture de la procédure de sauvegarde", ""));
        assertEquals(Nature.APPEL, n("Autre arrêt de la Cour d'Appel", "Arrêt de la Cour d'Appel de Versailles…"));
        assertEquals(Nature.AUTRE, n("Jugement modifiant la date de cessation des paiements", ""));
    }

    @Test
    void formulesDesTribunauxJudiciaires() {
        assertEquals(Nature.CLOTURE_INSUFFISANCE_ACTIF, autre("Clôture pour insuffisance d’actif - N° RG : 25/1"));
        assertEquals(Nature.OUVERTURE_LJ, autre("Ouvre les opérations de la liquidation judiciaire - Liquidateur : X"));
        assertEquals(Nature.OUVERTURE_LJ, autre("Ouvre les opérations de la liquidation judiciaire simplifiée"));
        assertEquals(Nature.OUVERTURE_RJ, autre("Ouvre la procédure de redressement - Mandataire : X"));
        assertEquals(Nature.CONVERSION_LJ, autre("Prononce la liquidation judiciaire sur conversion de la procédure de redressement"));
        assertEquals(Nature.CONVERSION_LJ, autre("Ouvre la liquidation judiciaire après résolution du plan de redressement"));
        assertEquals(Nature.CONVERSION_RJ, autre("Ouvre la procédure de redressement après conversion de la procédure de sauvegarde"));
        assertEquals(Nature.PLAN_REDRESSEMENT, autre("Arrête un plan de redressement"));
        assertEquals(Nature.OUVERTURE_SAUVEGARDE, autre("Ouvre la procédure de sauvegarde"));
        assertEquals(Nature.ETAT_CREANCES, autre("BODACC état des créances"));
        assertEquals(Nature.ETAT_CREANCES, autre("ETAT DES CREANCES"));
        assertEquals(Nature.OUVERTURE_LJ, autre("Jugement prononçant la liquidation judiciaire simplifiée désignant liquidateur"));
        assertEquals(Nature.ADMINISTRATION_PROVISOIRE, autre("Désignation d’un administrateur provisoire - articles 29-1 "
                + "et suivants de la loi n° 65-557 du 10 juillet 1965"));
        assertEquals(Nature.AUTRE, autre("Ordonnance Juge commissaire: Acceptation"));
        assertEquals(Nature.AUTRE, autre(null));
    }

    @Test
    void famillesDediees() {
        assertEquals(Nature.CONCILIATION, Procedures.classer("conciliation", "Jugement d'homologation de l'accord", ""));
        assertEquals(Nature.RETABLISSEMENT_PROFESSIONNEL, Procedures.classer("retablissement_professionnel",
                "Jugement prononçant la clôture de la procédure de rétablissement professionnel", ""));
    }

    @Test
    void clausesDila() {
        String toutes = "(familleavis = \"collective\") or (familleavis = \"conciliation\") "
                + "or (familleavis = \"retablissement_professionnel\")";
        assertEquals(toutes, Procedures.clause(List.of()));
        assertEquals(toutes, Procedures.clause(List.of(Nature.PLAN_CESSION, Nature.AUTRE)));
        assertEquals("(" + toutes + ") and (jugement like \"plan de cession\")",
                Procedures.clause(List.of(Nature.PLAN_CESSION)));
        assertEquals("familleavis = \"conciliation\"", Procedures.clause(List.of(Nature.CONCILIATION)));
        String mixte = Procedures.clause(List.of(Nature.CONCILIATION, Nature.SANCTION));
        assertTrue(mixte.endsWith("and ((familleavis = \"conciliation\") or (jugement like \"faillite personnelle\") "
                + "or (jugement like \"interdiction de gérer\"))"), mixte);
        assertEquals(Nature.SANCTION, Nature.of("sanction"));
        assertTrue(Nature.codes().containsAll(List.of("ouverture_lj", "autre", "appel")));
    }
}
