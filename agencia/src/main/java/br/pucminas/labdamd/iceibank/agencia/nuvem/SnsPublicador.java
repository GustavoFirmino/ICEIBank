/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte F (nuvem local)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.nuvem;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.SnsClientBuilder;
import java.io.UncheckedIOException;
import java.net.URI;
import java.time.Duration;

/**
 * Publica no SNS (no LocalStack, via AWS_ENDPOINT_URL; na AWS real, sem essa variavel). So fica ativo
 * com SNS_TOPIC_ARN definido. Prazo curto e sem retentativas do SDK: a nuvem nunca pode segurar o banco.
 */
@Component
public class SnsPublicador implements PublicadorNuvem {

    private final String topico;
    private final ObjectMapper objectMapper;
    private final SnsClient cliente;

    public SnsPublicador(@Value("${nuvem.sns-topic-arn:}") String topico,
                         @Value("${nuvem.endpoint:}") String endpoint,
                         @Value("${nuvem.regiao:us-east-1}") String regiao,
                         ObjectMapper objectMapper) {
        this.topico = topico;
        this.objectMapper = objectMapper;
        if (topico.isBlank()) {
            this.cliente = null;
            return;
        }
        SnsClientBuilder construtor = SnsClient.builder()
                .region(Region.of(regiao))
                .credentialsProvider(DefaultCredentialsProvider.create())
                .httpClientBuilder(UrlConnectionHttpClient.builder()
                        .connectionTimeout(Duration.ofSeconds(1))
                        .socketTimeout(Duration.ofSeconds(2)))
                .overrideConfiguration(c -> c.apiCallTimeout(Duration.ofSeconds(2))
                        .retryStrategy(r -> r.maxAttempts(1)));
        if (!endpoint.isBlank()) {
            construtor.endpointOverride(URI.create(endpoint));
        }
        this.cliente = construtor.build();
    }

    @Override
    public boolean ativo() {
        return cliente != null;
    }

    @Override
    public void publicar(EventoTransferencia evento) {
        try {
            String mensagem = objectMapper.writeValueAsString(evento);
            cliente.publish(p -> p.topicArn(topico).message(mensagem));
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException(e);
        }
    }

    @PreDestroy
    public void fechar() {
        if (cliente != null) {
            cliente.close();
        }
    }
}
