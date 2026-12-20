package app.eactes.legi.api;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import app.eactes.legi.consult.ArticleService;
import app.eactes.legi.consult.ArticleLinkService;
import app.eactes.legi.consult.Responses;
import app.eactes.legi.consult.SectionService;
import app.eactes.legi.consult.TextService;
import app.eactes.legi.generated.api.ConsultControllerApi;
import app.eactes.legi.generated.model.ArticleCidRequest;
import app.eactes.legi.generated.model.ArticleConsultWithIdAndNum;
import app.eactes.legi.generated.model.ArticleRequest;
import app.eactes.legi.generated.model.CodeConsultRequest;
import app.eactes.legi.generated.model.CodeConsultWithAncienId;
import app.eactes.legi.generated.model.ConcordanceLinksRequest;
import app.eactes.legi.generated.model.ConsultTextResponse;
import app.eactes.legi.generated.model.GetArticleResponse;
import app.eactes.legi.generated.model.GetListArticleResponse;
import app.eactes.legi.generated.model.GetListSectionResponse;
import app.eactes.legi.generated.model.LawDecreeConsultRequest;
import app.eactes.legi.generated.model.LegiConsultRequest;
import app.eactes.legi.generated.model.LegiSommaireConsultRequest;
import app.eactes.legi.generated.model.RelatedLinksArticleRequest;
import app.eactes.legi.generated.model.RelatedLinksArticleResponse;
import app.eactes.legi.generated.model.SameNumArticleRequest;
import app.eactes.legi.generated.model.SectionCidRequest;
import app.eactes.legi.generated.model.SectionsRevisionArticleResponse;
import tools.jackson.databind.node.ObjectNode;

/**
 * Légifrance "Consult Controller". Implemented operations answer like the live API (see
 * app.eactes.legi.consult.Piste); the others keep the generated 501.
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
