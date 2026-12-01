/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte B (participante do 2PC)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.twopc;

import br.pucminas.labdamd.iceibank.agencia.auth.TokenInternoFilter;
import br.pucminas.labdamd.iceibank.agencia.config.AgenciaProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Cliente HTTP para as rotas internas de OUTRAS agencias: ja anexa o token compartilhado e aplica o prazo. */
@Component
public class ClienteInterno {

    public record Resposta(int status, String corpo) {
        public boolean sucesso() {
            return status / 100 == 2;
        }
    }

    private final AgenciaProperties agencia;
    private final ObjectMapper objectMapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
            .version(HttpClient.Version.HTTP_1_1).build();

    public ClienteInterno(AgenciaProperties agencia, ObjectMapper objectMapper) {
        this.agencia = agencia;
        this.objectMapper = objectMapper;
    }

    public Resposta postar(int destino, String caminho, Object corpo, Duration prazo) throws IOException {
        return enviar(requisicao(destino, caminho, prazo).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(corpo))).build());
    }

    public Resposta obter(int destino, String caminho, Duration prazo) throws IOException {
        return enviar(requisicao(destino, caminho, prazo).GET().build());
    }

    private HttpRequest.Builder requisicao(int destino, String caminho, Duration prazo) {
        return HttpRequest.newBuilder(URI.create(agencia.urlDaAgencia(destino) + caminho))
                .timeout(prazo)
                .header(TokenInternoFilter.CABECALHO, agencia.tokenInterno());
    }

    private Resposta enviar(HttpRequest requisicao) throws IOException {
        try {
            HttpResponse<String> resposta = http.send(requisicao, HttpResponse.BodyHandlers.ofString());
            return new Resposta(resposta.statusCode(), resposta.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrompido ao chamar outra agencia.", e);
        }
    }
}
