package dev.evidence.probe;

import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.sql.*;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

/** Optional pgvector recall; canonical price/details are always re-read from business MySQL. */
@Component
public class VectorSearch {
    private final ProbeProperties cfg;private final ObjectMapper json;
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    public VectorSearch(ProbeProperties cfg,ObjectMapper json){this.cfg=cfg;this.json=json;}
    public boolean enabled(){return cfg.vectorUrl()!=null&&!cfg.vectorUrl().isBlank();}
    public List<Integer> search(String query,int topK)throws Exception {
        if(!enabled())return List.of();
        String vector=embed(query);
        try(var conn=connect();
            var sql=conn.prepareStatement("SELECT product_id FROM ai_product_embedding WHERE model=? ORDER BY embedding <=> CAST(? AS vector) LIMIT ?")) {
            sql.setQueryTimeout(2);sql.setString(1,cfg.embeddingModel());sql.setString(2,vector);sql.setInt(3,Math.min(30,Math.max(1,topK)));
            try(var rows=sql.executeQuery()){List<Integer> ids=new ArrayList<>();while(rows.next())ids.add(rows.getInt(1));return ids;}
        }
    }
    public void upsert(int productId,String text)throws Exception {
        if(!enabled())throw new IllegalStateException("VECTOR_DB_URL is required");
        String vector=embed(text);
        try (var conn = connect()) {
            conn.setAutoCommit(false);
            try (var catalogue = conn.prepareStatement("""
                    INSERT INTO product_vector(product_id, content, embedding) VALUES (?, ?, CAST(? AS vector))
                    ON CONFLICT(product_id) DO UPDATE SET content = EXCLUDED.content,
                        embedding = EXCLUDED.embedding, update_time = CURRENT_TIMESTAMP
                    """);
                 var probe = conn.prepareStatement("""
                    INSERT INTO ai_product_embedding(product_id, model, embedding) VALUES (?, ?, CAST(? AS vector))
                    ON CONFLICT(product_id, model) DO UPDATE SET embedding = EXCLUDED.embedding
                    """)) {
                catalogue.setQueryTimeout(2);
                catalogue.setInt(1, productId);
                catalogue.setString(2, text);
                catalogue.setString(3, vector);
                catalogue.executeUpdate();
                probe.setQueryTimeout(2);
                probe.setInt(1, productId);
                probe.setString(2, cfg.embeddingModel());
                probe.setString(3, vector);
                probe.executeUpdate();
                conn.commit();
            } catch (SQLException failure) {
                conn.rollback();
                throw failure;
            }
        }
    }
    private String embed(String text)throws Exception {
        if(text==null||text.length()>4000)throw new IllegalArgumentException("Embedding input too long");
        var req=HttpRequest.newBuilder(URI.create(cfg.ollamaUrl()+"/api/embed")).timeout(Duration.ofSeconds(8)).header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("model",cfg.embeddingModel(),"input",text)))).build();
        var res=client.send(req,HttpResponse.BodyHandlers.ofInputStream());
        try(var body=res.body()) {
            if(res.statusCode()!=200)throw new java.io.IOException("Embedding HTTP "+res.statusCode());
            byte[] bytes=body.readNBytes(262145);if(bytes.length>262144)throw new java.io.IOException("Embedding response too large");
            var embedding=json.readTree(bytes).path("embeddings").path(0);
            if(!embedding.isArray()||embedding.size()!=cfg.embeddingDimensions())throw new java.io.IOException("Embedding dimension mismatch");
            for(var v:embedding)if(!v.isNumber()||!Double.isFinite(v.asDouble()))throw new java.io.IOException("Invalid embedding value");
            return embedding.toString();
        }
    }
    private Connection connect()throws SQLException {
        var p=new Properties();p.setProperty("user",cfg.vectorUser());p.setProperty("password",cfg.vectorPassword());p.setProperty("connectTimeout","2");p.setProperty("socketTimeout","3");
        return DriverManager.getConnection(cfg.vectorUrl(),p);
    }
}
