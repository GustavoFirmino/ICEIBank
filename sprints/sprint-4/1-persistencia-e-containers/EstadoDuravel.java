/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte A (persistencia atomica)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.persistencia;

import br.pucminas.labdamd.iceibank.agencia.config.AgenciaProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Estado duravel de UMA agencia (contas, reservas e transacoes) em UM unico arquivo, para que uma
 * mudanca de saldo e a mudanca de estado da transacao sejam gravadas juntas ou nenhuma delas.
 *
 * Gravacao atomica: escreve num arquivo temporario, forca a gravacao em disco (fsync, via
 * FileChannel.force) e so entao renomeia para o nome definitivo (ATOMIC_MOVE). Uma queda no meio
 * deixa o arquivo antigo inteiro, nunca um arquivo pela metade.
 *
 * Concorrencia (o Java atende cada requisicao em uma thread): toda leitura e escrita passa por
 * transacao()/ler(), que sao synchronized. Nenhuma chamada de rede pode ser feita dentro delas.
 * Se a mudanca ou a gravacao falhar, a memoria volta ao ultimo estado persistido.
 *
 * Importante: quem chama NAO deve guardar referencias a objetos de Dados entre duas transacoes
 * (uma falha as substitui); busque de novo pelo id.
 */
@Component
public class EstadoDuravel {

    private static final ObjectMapper MAPPER = JsonMapper.builder().addModule(new JavaTimeModule()).build();

    private final Path arquivo; // null = somente em memoria (testes)
    private Dados dados;
    private byte[] persistido;

    @Autowired
    public EstadoDuravel(AgenciaProperties agencia) {
        this(Paths.get(agencia.dataDir(), "estado-agencia-" + agencia.id() + ".json"));
    }

    public EstadoDuravel(Path arquivo) {
        this.arquivo = arquivo;
        carregar();
    }

    private EstadoDuravel() {
        this.arquivo = null;
        this.dados = new Dados();
        this.persistido = serializar(dados);
    }

    public static EstadoDuravel emMemoria() {
        return new EstadoDuravel();
    }

    private void carregar() {
        try {
            Files.createDirectories(arquivo.toAbsolutePath().getParent());
            if (Files.exists(arquivo)) {
                persistido = Files.readAllBytes(arquivo);
                // arquivo ilegivel derruba a subida de proposito: comecar vazio apagaria o dinheiro
                dados = MAPPER.readValue(persistido, Dados.class);
            } else {
                dados = new Dados();
                persistido = serializar(dados);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Estado ilegivel em " + arquivo, e);
        }
    }

    public synchronized <T> T ler(Function<Dados, T> leitura) {
        return leitura.apply(dados);
    }

    /** Executa a mudanca e a grava em disco antes de voltar. */
    public synchronized <T> T transacao(Function<Dados, T> mudanca) {
        boolean confirmada = false;
        try {
            T resultado = mudanca.apply(dados);
            salvar();
            confirmada = true;
            return resultado;
        } finally {
            if (!confirmada) {
                desfazer();
            }
        }
    }

    public synchronized void alterar(Consumer<Dados> mudanca) {
        transacao(d -> {
            mudanca.accept(d);
            return null;
        });
    }

    private void desfazer() {
        if (Arrays.equals(serializar(dados), persistido)) {
            return; // falhou antes de mudar qualquer coisa (validacao): nada a restaurar
        }
        try {
            dados = MAPPER.readValue(persistido, Dados.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void salvar() {
        byte[] novo = serializar(dados);
        if (Arrays.equals(novo, persistido)) {
            return;
        }
        if (arquivo != null) {
            gravarAtomico(novo);
        }
        persistido = novo;
    }

    private void gravarAtomico(byte[] conteudo) {
        Path temporario = arquivo.resolveSibling(arquivo.getFileName() + ".tmp");
        try {
            try (FileChannel canal = FileChannel.open(temporario, StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer buffer = ByteBuffer.wrap(conteudo);
                while (buffer.hasRemaining()) {
                    canal.write(buffer);
                }
                canal.force(true); // fsync: os bytes estao no disco antes do rename
            }
            renomear(temporario);
        } catch (IOException e) {
            throw new UncheckedIOException("Falha ao gravar o estado em " + arquivo, e);
        }
    }

    private void renomear(Path temporario) throws IOException {
        // no Windows um antivirus pode segurar o arquivo por alguns milissegundos
        for (int tentativa = 1; ; tentativa++) {
            try {
                Files.move(temporario, arquivo, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (AccessDeniedException e) {
                if (tentativa == 10) {
                    throw e;
                }
                try {
                    Thread.sleep(20L * tentativa);
                } catch (InterruptedException interrompida) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    private static byte[] serializar(Dados dados) {
        try {
            return MAPPER.writeValueAsBytes(dados);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
