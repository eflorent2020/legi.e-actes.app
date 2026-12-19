package app.eactes.legi.api;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import app.eactes.legi.consult.ArticleService;
import app.eactes.legi.consult.Responses;
import app.eactes.legi.generated.api.ConsultControllerApi;
import app.eactes.legi.generated.model.ArticleCidRequest;
import app.eactes.legi.generated.model.ArticleConsultWithIdAndNum;
import app.eactes.legi.generated.model.ArticleRequest;
import app.eactes.legi.generated.model.GetArticleResponse;
import app.eactes.legi.generated.model.GetListArticleResponse;

/**
 * Légifrance "Consult Controller". Implemented operations answer like the live API (see
 * app.eactes.legi.consult.Piste); the others keep the generated 501.
 */
@RestController
public class ConsultController implements ConsultControllerApi {

    private final ArticleService articles;

    public ConsultController(ArticleService articles) {
        this.articles = articles;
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
}
