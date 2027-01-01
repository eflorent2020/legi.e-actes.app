package fr.alex_app.mcp.bodacc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.ObjectMapper;

/** Masquage des personnes physiques (paramètre masquer_personnes, bac à sable du plugin). */
class MasquageTest {

    static final ObjectMapper M = BodaccTest.M;

    @Test
    void personnePhysiqueMasquee() throws IOException {
        Annonce a = new Annonce(BodaccTest.fixture("annonce-rp.json").path("results").get(0), M);
        assertTrue(Masquage.personnePhysique(a));
        Annonce m = Masquage.masquer(a, M);
        String t = AnnonceFormat.complete(m);
        assertTrue(t.contains("id : ⟦ID:A202602384036⟧"), t);
        assertTrue(t.contains("Commerçant : ⟦P:DUPONT, Jeanne⟧"), t);
        assertTrue(t.contains("Nom : ⟦P:DUPONT Jeanne⟧"), t);
        assertTrue(t.contains("Adresse : CAVAILLON"), t);
        assertTrue(t.contains("Texte : Prononce le rétablissement personnel sans LJ - [RG masqué]"), t);
        for (String fuite : List.of("7 rue des Lilas", "84300", "26/01019", "bodacc.fr", "Prénom"))
            assertFalse(t.contains(fuite), fuite + " : " + t);
        assertEquals("", AnnonceFormat.siren(m));
        assertEquals("", RetablissementPersonnel.numeroRg(m.complementJugement()));
    }

    @Test
    void personneMoraleIntacte() throws IOException {
        Annonce a = new Annonce(BodaccTest.fixture("annonce-vente.json").path("results").get(0), M);
        assertFalse(Masquage.personnePhysique(a));
        assertSame(a, Masquage.masquer(a, M));
    }

    @Test
    void textesLibres() {
        List<String> noms = Masquage.variantes(List.of("MARTIN, Paul", "Li"));
        assertEquals(List.of("MARTIN, Paul", "MARTIN Paul", "Paul MARTIN", "MARTIN"), noms);
        assertEquals("Par jugement du 3 mai, ⟦P:Paul MARTIN⟧ demeurant [adresse masquée], [code postal masqué] Nice "
                + "(SIREN [SIREN masqué]), [RG masqué] ; ⟦P:Martin⟧ est dessaisi.",
                Masquage.masquerTexte("Par jugement du 3 mai, Paul MARTIN demeurant 12 bis rue de la Paix, 06000 Nice "
                        + "(SIREN 123 456 789), N° RG : 26/00054 ; Martin est dessaisi.", noms));
    }
}
