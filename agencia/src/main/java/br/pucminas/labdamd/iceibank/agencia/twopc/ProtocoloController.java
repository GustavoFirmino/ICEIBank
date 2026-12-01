/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte B (participante do 2PC)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.twopc;

import br.pucminas.labdamd.iceibank.agencia.clock.RelogioVetorialService;
import br.pucminas.labdamd.iceibank.agencia.persistencia.EstadoDuravel;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.LinkedHashMap;
import java.util.Map;

/** Rotas internas do 2PC (so outras agencias: ver TokenInternoFilter). */
@RestController
@RequestMapping("/2pc")
public class ProtocoloController {

    private final ParticipanteService participante;
    private final CoordenadorService coordenador;
    private final TransferenciaDistribuidaService transferencias;
    private final EstadoDuravel estado;
    private final RelogioVetorialService relogio;
    private final ObjectMapper objectMapper;

    public ProtocoloController(ParticipanteService participante, CoordenadorService coordenador,
                               TransferenciaDistribuidaService transferencias, EstadoDuravel estado,
                               RelogioVetorialService relogio, ObjectMapper objectMapper) {
        this.participante = participante;
        this.coordenador = coordenador;
        this.transferencias = transferencias;
        this.estado = estado;
        this.relogio = relogio;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/coordenar")
    public ResponseEntity<Object> coordenar(@RequestBody Mensagens.CoordenarRequest pedido) {
        return transferencias.coordenarPedidoEncaminhado(pedido);
    }

    @PostMapping("/preparar")
    public Mensagens.VotoResponse preparar(@RequestBody Mensagens.PrepararRequest requisicao) {
        return participante.preparar(requisicao);
    }

    @PostMapping("/decidir")
    public ResponseEntity<Mensagens.DecidirResponse> decidir(@RequestBody Mensagens.DecidirRequest requisicao) {
        Mensagens.DecidirResponse resposta = participante.decidir(requisicao);
        return ResponseEntity.status(resposta.ok() ? HttpStatus.OK : HttpStatus.CONFLICT).body(resposta);
    }

    @GetMapping("/status/{txId}")
    public Mensagens.StatusResponse status(@PathVariable String txId) {
        return coordenador.statusDe(txId);
    }

    /** Observabilidade (Parte E): o que esta agencia sabe de cada transacao. */
    @GetMapping("/transacoes")
    public JsonNode transacoes() {
        // converte para JSON ainda dentro da trava: ninguem altera os objetos durante a copia
        Map<String, Object> corpo = new LinkedHashMap<>();
        return estado.ler(dados -> {
            corpo.put("coordenacoes", dados.coordenacoes.values());
            corpo.put("participacoes", dados.participacoes.values());
            corpo.put("vetor", relogio.valorAtual());
            corpo.put("eventosPendentesNaNuvem", dados.outbox.keySet());
            return objectMapper.valueToTree(corpo);
        });
    }
}
