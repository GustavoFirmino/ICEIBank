/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte A (testes da persistencia)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.persistencia;

import br.pucminas.labdamd.iceibank.agencia.conta.Conta;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class EstadoDuravelTest {

    @TempDir
    Path pasta;

    @Test
    void contasEReservasSobrevivemAUmReinicio() {
        Path arquivo = pasta.resolve("estado.json");
        EstadoDuravel antes = new EstadoDuravel(arquivo);
        antes.alterar(d -> d.contas.put(0L, new Conta(0, "Ana", 1000)));
        antes.alterar(d -> d.contas.get(0L).reservar(300));
        antes.alterar(d -> d.mensagensAplicadas.add("m-1"));

        EstadoDuravel depois = new EstadoDuravel(arquivo);

        assertEquals(1000, (long) depois.ler(d -> d.contas.get(0L).saldo()));
        assertEquals(300, (long) depois.ler(d -> d.contas.get(0L).reservado()));
        assertTrue((boolean) depois.ler(d -> d.mensagensAplicadas.contains("m-1")));
        assertFalse(Files.exists(pasta.resolve("estado.json.tmp")), "o temporario foi renomeado");
    }

    @Test
    void mudancaQueFalhaNoMeioNaoDeixaEfeitoNaMemoriaNemNoDisco() {
        Path arquivo = pasta.resolve("estado.json");
        EstadoDuravel estado = new EstadoDuravel(arquivo);
        estado.alterar(d -> d.contas.put(0L, new Conta(0, "Ana", 1000)));

        assertThrows(IllegalStateException.class, () -> estado.alterar(d -> {
            d.contas.get(0L).depositar(500);
            throw new IllegalStateException("caiu no meio");
        }));

        assertEquals(1000, (long) estado.ler(d -> d.contas.get(0L).saldo()));
        assertEquals(1000, (long) new EstadoDuravel(arquivo).ler(d -> d.contas.get(0L).saldo()));
    }

    @Test
    void arquivoCorrompidoImpedeASubidaEmVezDeComecarVazio() throws IOException {
        Path arquivo = pasta.resolve("estado.json");
        Files.writeString(arquivo, "{\"contas\": {\"0\": ");

        assertThrows(UncheckedIOException.class, () -> new EstadoDuravel(arquivo));
    }

    @Test
    void restoDeUmaEscritaInterrompidaNaoAfetaOEstado() throws IOException {
        Path arquivo = pasta.resolve("estado.json");
        new EstadoDuravel(arquivo).alterar(d -> d.contas.put(0L, new Conta(0, "Ana", 1000)));
        Files.writeString(pasta.resolve("estado.json.tmp"), "lixo pela metade");

        assertEquals(1000, (long) new EstadoDuravel(arquivo).ler(d -> d.contas.get(0L).saldo()));
    }
}
