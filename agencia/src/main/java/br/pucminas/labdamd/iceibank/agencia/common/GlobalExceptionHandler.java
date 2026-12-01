/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 1 - Parte C (API REST/MVC de contas)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.common;

import br.pucminas.labdamd.iceibank.agencia.common.exceptions.MensageriaIndisponivelException;
import br.pucminas.labdamd.iceibank.agencia.common.exceptions.ContaDuplicadaException;
import br.pucminas.labdamd.iceibank.agencia.common.exceptions.ContaNaoEncontradaException;
import br.pucminas.labdamd.iceibank.agencia.common.exceptions.DadosInvalidosException;
import br.pucminas.labdamd.iceibank.agencia.common.exceptions.ParticaoInvalidaException;
import br.pucminas.labdamd.iceibank.agencia.common.exceptions.SaldoInsuficienteException;
import br.pucminas.labdamd.iceibank.agencia.common.exceptions.ValorInvalidoException;
import br.pucminas.labdamd.iceibank.agencia.common.exceptions.ConflitoSincronizacaoException;
import org.springframework.http.HttpStatus;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Mapeia excecoes de dominio para respostas HTTP com o status correto. */
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(ContaNaoEncontradaException.class)
    public ResponseEntity<ErroResponse> tratarContaNaoEncontrada(ContaNaoEncontradaException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErroResponse(ex.getMessage()));
    }

    @ExceptionHandler(SaldoInsuficienteException.class)
    public ResponseEntity<ErroResponse> tratarSaldoInsuficiente(SaldoInsuficienteException ex) {
        // Sprint 4: 422 (requisicao valida, mas o saldo disponivel nao cobre a operacao)
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(new ErroResponse(ex.getMessage()));
    }

    @ExceptionHandler(ParticaoInvalidaException.class)
    public ResponseEntity<ErroResponse> tratarParticaoInvalida(ParticaoInvalidaException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new ErroResponse(ex.getMessage()));
    }

    @ExceptionHandler(ContaDuplicadaException.class)
    public ResponseEntity<ErroResponse> tratarContaDuplicada(ContaDuplicadaException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ErroResponse(ex.getMessage()));
    }

    @ExceptionHandler(MensageriaIndisponivelException.class)
    public ResponseEntity<ErroResponse> tratarMensageriaIndisponivel(MensageriaIndisponivelException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new ErroResponse(ex.getMessage()));
    }

    /** Sprint 3: 409 com o estado atual, para o app decidir o que fazer com a operacao pendente. */
    @ExceptionHandler(ConflitoSincronizacaoException.class)
    public ResponseEntity<Map<String, Object>> tratarConflitoSincronizacao(ConflitoSincronizacaoException ex) {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("erro", ex.getMessage());
        corpo.put("vetorConhecido", ex.vetorConhecido());
        corpo.put("vetorAtual", ex.vetorAtual());
        corpo.put("contaAtual", ex.contaAtual());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(corpo);
    }

    @ExceptionHandler(ValorInvalidoException.class)
    public ResponseEntity<ErroResponse> tratarValorInvalido(ValorInvalidoException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new ErroResponse(ex.getMessage()));
    }

    @ExceptionHandler(DadosInvalidosException.class)
    public ResponseEntity<ErroResponse> tratarDadosInvalidos(DadosInvalidosException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new ErroResponse(ex.getMessage()));
    }
}
