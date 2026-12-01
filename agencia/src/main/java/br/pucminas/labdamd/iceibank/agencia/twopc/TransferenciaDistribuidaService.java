/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte C (coordenador do 2PC)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.twopc;

import br.pucminas.labdamd.iceibank.agencia.bully.BullyService;
import br.pucminas.labdamd.iceibank.agencia.common.exceptions.DadosInvalidosException;
import br.pucminas.labdamd.iceibank.agencia.config.AgenciaProperties;
import br.pucminas.labdamd.iceibank.agencia.config.DoisPcProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;

/**
 * Porta de entrada das transferencias com 2PC: qualquer agencia recebe o pedido do cliente, mas quem
 * COORDENA e sempre a lider do Bully. Quem nao e lider encaminha o pedido a ela.
 */
@Service
public class TransferenciaDistribuidaService {

    private final AgenciaProperties agencia;
    private final BullyService bully;
    private final CoordenadorService coordenador;
    private final ClienteInterno cliente;
    private final ObjectMapper objectMapper;
    private final Duration prazoDeEncaminhamento;

    public TransferenciaDistribuidaService(AgenciaProperties agencia, BullyService bully,
                                           CoordenadorService coordenador, ClienteInterno cliente,
                                           ObjectMapper objectMapper, DoisPcProperties propriedades) {
        this.agencia = agencia;
        this.bully = bully;
        this.coordenador = coordenador;
        this.cliente = cliente;
        this.objectMapper = objectMapper;
        this.prazoDeEncaminhamento = Duration.ofMillis(propriedades.timeoutEncaminhamentoMs());
    }

    /** 200 = COMMIT; 422 = ABORT; 503 = sem lider ou coordenador inacessivel. */
    public ResponseEntity<Object> transferir(Mensagens.CoordenarRequest pedido) {
        validar(pedido);
        Integer lider = bully.obterLiderAtual();
        if (lider == null) {
            return indisponivel("Sem lider eleito no momento. Nada foi aplicado; tente novamente.");
        }
        if (lider == agencia.id()) {
            return responder(coordenador.coordenar(pedido));
        }
        try {
            ClienteInterno.Resposta resposta = cliente.postar(lider, "/2pc/coordenar", pedido, prazoDeEncaminhamento);
            if (resposta.status() == HttpStatus.CONFLICT.value() && resposta.corpo().contains("nao e a lider")) {
                return indisponivel("A lider mudou durante o pedido. Nada foi aplicado; tente novamente.");
            }
            return ResponseEntity.status(resposta.status()).body(objectMapper.readTree(resposta.corpo()));
        } catch (IOException e) {
            // Nao sabemos se a lider chegou a decidir. Se decidiu COMMIT, o 2PC conclui sozinho.
            return indisponivel("Coordenador indisponivel. Ou nada foi aplicado, ou o 2PC concluira a transferencia "
                    + "sozinho: consulte o saldo antes de tentar de novo.");
        }
    }

    /** Rota interna: outra agencia pede para esta, a lider, coordenar. */
    public ResponseEntity<Object> coordenarPedidoEncaminhado(Mensagens.CoordenarRequest pedido) {
        Integer lider = bully.obterLiderAtual();
        if (lider == null || lider != agencia.id()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("erro", "Esta agencia nao e a lider."));
        }
        validar(pedido);
        return responder(coordenador.coordenar(pedido));
    }

    private void validar(Mensagens.CoordenarRequest pedido) {
        if (pedido.idOrigem() < 0 || pedido.idDestino() < 0 || pedido.valor() <= 0) {
            throw new DadosInvalidosException("Informe idOrigem, idDestino (>= 0) e valor (> 0).");
        }
        if (pedido.idOrigem() == pedido.idDestino()) {
            throw new DadosInvalidosException("Origem e destino devem ser diferentes.");
        }
    }

    private static ResponseEntity<Object> responder(Mensagens.ResultadoTransferencia resultado) {
        HttpStatus status = switch (resultado.resultado()) {
            case "COMMIT" -> HttpStatus.OK;
            case "ABORT" -> HttpStatus.UNPROCESSABLE_ENTITY;
            default -> HttpStatus.CONFLICT;
        };
        return ResponseEntity.status(status).body(resultado);
    }

    private static ResponseEntity<Object> indisponivel(String mensagem) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("erro", mensagem));
    }
}
