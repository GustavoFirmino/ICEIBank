/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte F (nuvem local)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.serverless;

import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class ComprovantesTest {

    static class ArmazemFalso implements Armazem {
        final Map<String, String> s3 = new HashMap<>();
        final Map<String, Map<String, Object>> dynamo = new HashMap<>();
        String txIdQueFalha;

        @Override
        public void gravarComprovante(String txId, String json) {
            if (txId.equals(txIdQueFalha)) {
                throw new IllegalStateException("S3 indisponivel");
            }
            s3.put(txId, json);
        }

        @Override
        public boolean indexarSeNovo(String txId, Map<String, Object> campos) {
            return dynamo.putIfAbsent(txId, new LinkedHashMap<>(campos)) == null;
        }

        @Override
        public Optional<Map<String, Object>> buscarIndice(String txId) {
            return Optional.ofNullable(dynamo.get(txId));
        }

        @Override
        public Optional<String> lerComprovante(String txId) {
            return Optional.ofNullable(s3.get(txId));
        }
    }

    private final ArmazemFalso armazem = new ArmazemFalso();

    private static String evento(String txId, String resultado) {
        return "{\"txId\":\"" + txId + "\",\"resultado\":\"" + resultado
                + "\",\"idOrigem\":0,\"idDestino\":1,\"valor\":100,\"coordenador\":2,"
                + "\"decididaEm\":\"2026-12-01T10:00:00Z\"}";
    }

    private static SQSEvent lote(String... corpos) {
        SQSEvent evento = new SQSEvent();
        List<SQSEvent.SQSMessage> mensagens = Arrays.stream(corpos).map(corpo -> {
            SQSEvent.SQSMessage m = new SQSEvent.SQSMessage();
            m.setBody(corpo);
            m.setMessageId("msg-" + Math.abs(corpo.hashCode()));
            return m;
        }).toList();
        evento.setRecords(mensagens);
        return evento;
    }

    private SQSBatchResponse gerar(String... corpos) {
        return new GerarComprovante(armazem).handleRequest(lote(corpos), null);
    }

    @Test
    void gravaOComprovanteNoS3EOIndiceNoDynamo() {
        assertTrue(gerar(evento("tx-1", "COMMIT")).getBatchItemFailures().isEmpty());

        assertTrue(armazem.s3.get("tx-1").contains("Transferencia concluida."));
        assertEquals("COMMIT", armazem.dynamo.get("tx-1").get("resultado"));
        assertEquals(100L, armazem.dynamo.get("tx-1").get("valor"));
    }

    @Test
    void mensagemEntregueDuasVezesNaoDuplicaNemMudaOComprovante() throws InterruptedException {
        gerar(evento("tx-1", "COMMIT"));
        String primeiro = armazem.s3.get("tx-1");
        Thread.sleep(5);

        assertTrue(gerar(evento("tx-1", "COMMIT")).getBatchItemFailures().isEmpty());

        assertEquals(1, armazem.dynamo.size());
        assertEquals(primeiro, armazem.s3.get("tx-1"));
    }

    @Test
    void soAMensagemQueFalhouVoltaParaAFila() {
        armazem.txIdQueFalha = "tx-ruim";

        SQSBatchResponse resposta = gerar(evento("tx-1", "COMMIT"), evento("tx-ruim", "COMMIT"),
                "isto nao e json", evento("tx-3", "ABORT"));

        assertEquals(2, resposta.getBatchItemFailures().size());
        assertTrue(armazem.dynamo.containsKey("tx-1"));
        assertTrue(armazem.dynamo.containsKey("tx-3"));
        assertFalse(armazem.dynamo.containsKey("tx-ruim"), "sem comprovante, sem indice");
    }

    @Test
    void aceitaOEnvelopeDoSns() {
        String envelope = "{\"Type\":\"Notification\",\"Message\":\""
                + evento("tx-9", "ABORT").replace("\"", "\\\"") + "\"}";

        assertTrue(gerar(envelope).getBatchItemFailures().isEmpty());
        assertTrue(armazem.s3.get("tx-9").contains("Transferencia nao realizada."));
    }

    private Map<String, Object> consultar(String txId) {
        Map<String, Object> requisicao = new HashMap<>();
        requisicao.put("pathParameters", txId == null ? null : Map.of("txId", txId));
        return new ConsultarComprovante(armazem).handleRequest(requisicao, null);
    }

    @Test
    void consultaDevolveOComprovanteOu404() {
        gerar(evento("tx-1", "COMMIT"));

        Map<String, Object> achado = consultar("tx-1");
        assertEquals(200, achado.get("statusCode"));
        assertTrue(achado.get("body").toString().contains("\"txId\":\"tx-1\""));
        assertEquals(404, consultar("nao-existe").get("statusCode"));
        assertEquals(400, consultar(null).get("statusCode"));
        assertEquals(400, consultar("../segredo").get("statusCode"));
    }
}
