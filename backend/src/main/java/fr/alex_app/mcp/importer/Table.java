package fr.alex_app.mcp.importer;

import java.util.List;

/** Target tables and the column order of their rows (see V1__legi_schema.sql). */
enum Table {
    TEXTE_VERSION("texte_version", List.of("id", "fond", "texte_dir", "cid", "nature", "ancien_id", "origine", "url",
            "num", "num_parution", "num_sequence", "nor", "date_publi", "date_texte", "derniere_modification",
            "versions_a_venir", "origine_publi", "page_deb_publi", "page_fin_publi", "titre", "titrefull", "etat",
            "date_debut", "date_fin", "autorite", "ministere", "visas", "signataires", "tp", "nota", "abro", "rect",
            "import_run_id")),
    TEXTE_STRUCT("texte_struct", List.of("id", "fond", "texte_dir", "cid", "nature", "versions", "import_run_id")),
    SECTION_TA("section_ta", List.of("id", "fond", "texte_dir", "titre_ta", "commentaire", "texte_cid", "contexte",
            "import_run_id")),
    ARTICLE("article", List.of("id", "fond", "texte_dir", "nature", "ancien_id", "origine", "url", "num", "etat",
            "date_debut", "date_fin", "type", "texte_cid", "contexte", "versions", "bloc_textuel", "nota",
            "import_run_id")),
    STRUCTURE_ITEM("structure_item", List.of("parent_id", "parent_fond", "parent_dir", "position", "kind", "id", "cid", "num",
            "niv", "etat", "debut", "fin", "origine", "url", "titre")),
    LIEN("lien", List.of("source_id", "source_fond", "source_dir", "position", "typelien", "sens", "id", "cidtexte",
            "naturetexte", "numtexte", "nortexte", "datesignatexte", "num", "libelle")),
    ELI_VERSION("eli_version", List.of("eli", "position", "id", "debut", "fin", "etat")),
    ELI_ALIAS("eli_alias", List.of("alias", "target")),
    DECISION("decision", List.of("id", "fond", "texte_dir", "ancien_id", "origine", "url", "nature", "titre",
            "date_dec", "juridiction", "numero", "solution", "numeros_affaires", "publi_bull", "formation",
            "form_dec_att", "date_dec_att", "siege_appel", "juri_prem", "lieu_prem", "demandeur", "defendeur",
            "president", "avocat_gl", "avocats", "rapporteur", "bloc_textuel", "sommaire", "citation_jp",
            "import_run_id")),
    DECISION_LIEN("decision_lien", List.of("source_id", "source_fond", "source_dir", "position", "typelien", "sens",
            "id", "cidtexte", "naturetexte", "numtexte", "nortexte", "datesignatexte", "num", "libelle"));

    final String name;
    final List<String> columns;

    Table(String name, List<String> columns) {
        this.name = name;
        this.columns = columns;
    }
}
