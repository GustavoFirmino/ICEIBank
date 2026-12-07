/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 1 - Parte D (Transferencias)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.transferencia;

import br.pucminas.labdamd.iceibank.agencia.transferencia.dto.TransferenciaRequest;
import br.pucminas.labdamd.iceibank.agencia.transferencia.dto.TransferenciaResponse;
import br.pucminas.labdamd.iceibank.agencia.twopc.Mensagens;
import br.pucminas.labdamd.iceibank.agencia.twopc.TransferenciaDistribuidaService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Sprint 4: por padrao a transferencia usa o Two-Phase Commit. O fluxo do Sprint 2 (publicar no
 * RabbitMQ) continua disponivel com transferencia.protocolo=mensageria (TRANSFERENCIA_PROTOCOLO).
 */
@RestController
public class TransferenciasController {

    private final TransferenciaService transferenciaService;
    private final TransferenciaDistribuidaService transferenciaDistribuida;
    private final boolean usarMensageria;

    public TransferenciasController(TransferenciaService transferenciaService,
                                    TransferenciaDistribuidaService transferenciaDistribuida,
                                    @Value("${transferencia.protocolo:2pc}") String protocolo) {
        this.transferenciaService = transferenciaService;
        this.transferenciaDistribuida = transferenciaDistribuida;
        this.usarMensageria = "mensageria".equalsIgnoreCase(protocolo);
    }

    @PostMapping("/transferencias")
    public ResponseEntity<Object> transferir(@RequestBody TransferenciaRequest request) {
        if (usarMensageria) {
            return ResponseEntity.ok(transferenciaService.transferir(request));
        }
        return transferenciaDistribuida.transferir(new Mensagens.CoordenarRequest(
                request.idOrigem(), request.idDestino(), request.valor(), request.idOperacao()));
    }
}
