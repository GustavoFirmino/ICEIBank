/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte F (nuvem local)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.serverless;

import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** S3 e DynamoDB. Com AWS_ENDPOINT_URL (LocalStack) aponta para la; sem ela, para a AWS real. */
public class ArmazemAws implements Armazem {

    private final String bucket = variavel("BUCKET", "iceibank-comprovantes");
    private final String tabela = variavel("TABELA", "comprovantes");
    private final S3Client s3;
    private final DynamoDbClient dynamo;

    public ArmazemAws() {
        String endpoint = System.getenv("AWS_ENDPOINT_URL");
        S3ClientBuilder construtorS3 = S3Client.builder().httpClientBuilder(UrlConnectionHttpClient.builder());
        var construtorDynamo = DynamoDbClient.builder().httpClientBuilder(UrlConnectionHttpClient.builder());
        if (endpoint != null && !endpoint.isBlank()) {
            // path style: contra um endpoint local nao existe o subdominio "bucket.host"
            construtorS3.endpointOverride(URI.create(endpoint)).forcePathStyle(true);
            construtorDynamo.endpointOverride(URI.create(endpoint));
        }
        this.s3 = construtorS3.build();
        this.dynamo = construtorDynamo.build();
    }

    private static String variavel(String nome, String padrao) {
        String valor = System.getenv(nome);
        return valor == null || valor.isBlank() ? padrao : valor;
    }

    private static String chave(String txId) {
        return "comprovantes/" + txId + ".json";
    }

    @Override
    public void gravarComprovante(String txId, String json) {
        s3.putObject(p -> p.bucket(bucket).key(chave(txId)).contentType("application/json"),
                RequestBody.fromString(json));
    }

    @Override
    public boolean indexarSeNovo(String txId, Map<String, Object> campos) {
        Map<String, AttributeValue> item = new LinkedHashMap<>();
        item.put("txId", AttributeValue.fromS(txId));
        campos.forEach((nome, valor) -> item.put(nome, valor instanceof Number
                ? AttributeValue.fromN(valor.toString())
                : AttributeValue.fromS(String.valueOf(valor))));
        try {
            dynamo.putItem(p -> p.tableName(tabela).item(item).conditionExpression("attribute_not_exists(txId)"));
            return true;
        } catch (ConditionalCheckFailedException jaExiste) {
            return false;
        }
    }

    @Override
    public Optional<Map<String, Object>> buscarIndice(String txId) {
        GetItemResponse resposta = dynamo.getItem(g -> g.tableName(tabela)
                .key(Map.of("txId", AttributeValue.fromS(txId))));
        if (!resposta.hasItem() || resposta.item().isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> campos = new LinkedHashMap<>();
        resposta.item().forEach((nome, valor) -> campos.put(nome,
                valor.n() != null ? Long.valueOf(valor.n()) : valor.s()));
        return Optional.of(campos);
    }

    @Override
    public Optional<String> lerComprovante(String txId) {
        try {
            return Optional.of(s3.getObjectAsBytes(g -> g.bucket(bucket).key(chave(txId))).asUtf8String());
        } catch (NoSuchKeyException naoExiste) {
            return Optional.empty();
        }
    }
}
