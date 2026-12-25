package fr.alex_app.mcp.importer;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

class XmlReaderTest {

    @Test
    void contenuKeepsTheHtmlVerbatim() throws Exception {
        String xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <ARTICLE><BLOC_TEXTUEL><CONTENU>
                <p align="center">Art. 1&#13;</p><br/>Texte &amp; suite &lt;b&gt;<table border="1"><tr><td>a</td></tr></table>
                </CONTENU></BLOC_TEXTUEL><NOTA><CONTENU/></NOTA></ARTICLE>""";
        XNode root = XmlReader.parse(xml.getBytes(StandardCharsets.UTF_8));
        // verbatim, surrounding newlines included (the API layer decides how to present them)
        assertThat(root.html("BLOC_TEXTUEL")).isEqualTo(
                "\n<p align=\"center\">Art. 1&#13;</p><br/>Texte &amp; suite &lt;b&gt;"
                        + "<table border=\"1\"><tr><td>a</td></tr></table>\n");
        assertThat(root.html("NOTA")).isNull();
    }

    @Test
    void textAndAttributes() throws Exception {
        XNode root = XmlReader.parse("""
                <TEXTE cid="LEGITEXT1" nor=""><TITRE_TXT debut="2010-05-08">Code rural  </TITRE_TXT></TEXTE>"""
                .getBytes(StandardCharsets.UTF_8));
        assertThat(root.attr("cid")).isEqualTo("LEGITEXT1");
        assertThat(root.attr("nor")).isNull();
        assertThat(root.text("TITRE_TXT")).isEqualTo("Code rural  ");   // as published: the API returns it so
    }
}
