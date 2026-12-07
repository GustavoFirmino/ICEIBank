/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte B (participante do 2PC)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.twopc;

import br.pucminas.labdamd.iceibank.agencia.config.DoisPcProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.time.Duration;

@Component
public class CanalHttp implements CanalEntreAgencias {

    private final ClienteInterno cliente;
    private final ObjectMapper objectMapper;
    private final Duration prazo;

    public CanalHttp(ClienteInterno cliente, ObjectMapper objectMapper, DoisPcProperties propriedades) {
        this.cliente = cliente;
        this.objectMapper = objectMapper;
        this.prazo = Duration.ofMillis(propriedades.timeoutMs());
    }

    @Override
    public Mensagens.VotoResponse preparar(int agencia, Mensagens.PrepararRequest requisicao) throws IOException {
        return ler(cliente.postar(agencia, "/2pc/preparar", requisicao, prazo), Mensagens.VotoResponse.class);
    }

    @Override
    public Mensagens.DecidirResponse decidir(int agencia, Mensagens.DecidirRequest requisicao) throws IOException {
        return ler(cliente.postar(agencia, "/2pc/decidir", requisicao, prazo), Mensagens.DecidirResponse.class);
    }

    @Override
    public Mensagens.StatusResponse status(int agencia, String txId) throws IOException {
        return ler(cliente.obter(agencia, "/2pc/status/" + txId, prazo), Mensagens.StatusResponse.class);
    }

    private <T> T ler(ClienteInterno.Resposta resposta, Class<T> tipo) throws IOException {
        if (!resposta.sucesso()) {
            throw new IOException("A agencia respondeu HTTP " + resposta.status() + ": " + resposta.corpo());
        }
        return objectMapper.readValue(resposta.corpo(), tipo);
    }
}
