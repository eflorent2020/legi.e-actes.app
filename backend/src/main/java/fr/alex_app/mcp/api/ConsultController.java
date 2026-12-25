package fr.alex_app.mcp.api;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.mcp.consult.ArticleService;
import fr.alex_app.mcp.consult.ArticleLinkService;
import fr.alex_app.mcp.consult.Responses;
import fr.alex_app.mcp.consult.SectionService;
import fr.alex_app.mcp.consult.TextService;
import fr.alex_app.mcp.generated.api.ConsultControllerApi;
import fr.alex_app.mcp.generated.model.ArticleCidRequest;
import fr.alex_app.mcp.generated.model.ArticleConsultWithIdAndNum;
import fr.alex_app.mcp.generated.model.ArticleRequest;
import fr.alex_app.mcp.generated.model.CodeConsultRequest;
import fr.alex_app.mcp.generated.model.CodeConsultWithAncienId;
import fr.alex_app.mcp.generated.model.ConcordanceLinksRequest;
import fr.alex_app.mcp.generated.model.ConsultTextResponse;
import fr.alex_app.mcp.generated.model.GetArticleResponse;
import fr.alex_app.mcp.generated.model.GetListArticleResponse;
import fr.alex_app.mcp.generated.model.GetListSectionResponse;
import fr.alex_app.mcp.generated.model.LawDecreeConsultRequest;
import fr.alex_app.mcp.generated.model.LegiConsultRequest;
import fr.alex_app.mcp.generated.model.LegiSommaireConsultRequest;
import fr.alex_app.mcp.generated.model.RelatedLinksArticleRequest;
import fr.alex_app.mcp.generated.model.RelatedLinksArticleResponse;
import fr.alex_app.mcp.generated.model.SameNumArticleRequest;
import fr.alex_app.mcp.generated.model.SectionCidRequest;
import fr.alex_app.mcp.generated.model.SectionsRevisionArticleResponse;
import tools.jackson.databind.node.ObjectNode;

/**
 * Légifrance "Consult Controller". Implemented operations answer like the live API (see
 * fr.alex_app.mcp.consult.Piste); the others keep the generated 501.
 */
@RestController
public class ConsultController implements ConsultControllerApi {

    private final ArticleService articles;
    private final SectionService sections;
    private final ArticleLinkService links;
    private final TextService texts;

    public ConsultController(ArticleService articles, SectionService sections, ArticleLinkService links,
            TextService texts) {
        this.articles = articles;
        this.sections = sections;
        this.links = links;
        this.texts = texts;
    }

    @Override
    public ResponseEntity<GetArticleResponse> getArticleUsingPOST(ArticleRequest r) {
        return Responses.ok(articles.getArticle(r == null ? null : r.getId()));
    }

    @Override
    public ResponseEntity<GetArticleResponse> getArticleWithIdAndNumUsingPOST(ArticleConsultWithIdAndNum r) {
        return Responses.ok(articles.getArticleWithIdAndNum(r == null ? null : r.getId(), r == null ? null : r.getNum()));
    }

    @Override
    public ResponseEntity<GetListArticleResponse> getArticleByCidUsingPOST(ArticleCidRequest r) {
        return Responses.ok(articles.getArticleByCid(r == null ? null : r.getCid()));
    }

    @Override
    public ResponseEntity<GetListSectionResponse> getSectionByCidUsingPOST(SectionCidRequest r) {
        return Responses.ok(sections.getSectionByCid(r == null ? null : r.getCid()));
    }

    @Override
    public ResponseEntity<RelatedLinksArticleResponse> displayRelatedLinksArticleUsingPOST(
            RelatedLinksArticleRequest r) {
        return Responses.ok(links.related(r == null ? null : r.getArticleId()));
    }

    @Override
    public ResponseEntity<SectionsRevisionArticleResponse> displayConcordanceLinksArticleUsingPOST(
            ConcordanceLinksRequest r) {
        return Responses.ok(links.concordance(r == null ? null : r.getArticleId()));
    }

    @Override
    public ResponseEntity<SectionsRevisionArticleResponse> displaySameNumArticleUsingPOST(SameNumArticleRequest r) {
        return Responses.ok(links.sameNum(r == null ? null : r.getTextCid(), r == null ? null : r.getArticleCid(),
                r == null ? null : r.getArticleNum(), r == null ? null : r.getDate()));
    }

    @Override
    public ResponseEntity<ConsultTextResponse> displayLegiPartUsingPOST(LegiConsultRequest r) {
        return texte(texts.legiPart(r == null ? null : r.getTextId(), r == null ? null : r.getDate()));
    }

    @Override
    public ResponseEntity<ConsultTextResponse> displayLawDecreeUsingPOST(LawDecreeConsultRequest r) {
        return texte(texts.lawDecree(r == null ? null : r.getTextId(), r == null ? null : r.getDate()));
    }

    @Override
    public ResponseEntity<ConsultTextResponse> displayCodeUsingPOST(CodeConsultRequest r) {
        return texte(texts.code(r == null ? null : r.getTextId(), r == null ? null : r.getDate(),
                r == null ? null : r.getSctCid()));
    }

    @Override
    public ResponseEntity<ConsultTextResponse> displayCodeTableOfContentsUsingPOST(CodeConsultRequest r) {
        return texte(texts.tableMatieres(r == null ? null : r.getTextId(), r == null ? null : r.getDate()));
    }

    @Override
    public ResponseEntity<ConsultTextResponse> displayTextTableOfContentsUsingPOST(LegiSommaireConsultRequest r) {
        return texte(texts.tableMatieres(r == null ? null : r.getTextId(), r == null ? null : r.getDate()));
    }

    @Override
    public ResponseEntity<ConsultTextResponse> getCodeWithAncienIdUsingPOST(CodeConsultWithAncienId r) {
        return texte(texts.codeWithAncienId(r == null ? null : r.getAncienId()));
    }

    /** A text the service could not resolve answers PISTE's 400. */
    private static ResponseEntity<ConsultTextResponse> texte(ObjectNode body) {
        return body == null ? Responses.invalid() : Responses.ok(body);
    }
}
