/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 1 - Parte A (particao) / Sprint 4 - Parte A (configuracao para containers)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.config;

import br.pucminas.labdamd.iceibank.agencia.common.exceptions.ParticaoInvalidaException;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * Configuracao de particionamento e de rede entre agencias.
 *
 * Cada conta pertence a exatamente UMA agencia (particao, nao replicacao):
 * dado o id da conta, a agencia responsavel e id % totalAgencias.
 *
 * Sprint 4: em containers as agencias se enxergam pelo NOME do servico (agencia-1), nao por
 * localhost - por isso os hosts vem de variavel de ambiente. "dataDir" e onde ficam o estado
 * duravel e os logs (um volume no container). "tokenInterno" e o segredo compartilhado das
 * rotas internas (Bully e 2PC).
 */
@ConfigurationProperties(prefix = "agencia")
public record AgenciaProperties(int id, int totalAgencias, int portaBase,
                                @DefaultValue("localhost") List<String> hosts,
                                @DefaultValue("data") String dataDir,
                                @DefaultValue("") String tokenInterno) {

    @ConstructorBinding
    public AgenciaProperties {
    }

    /** Conveniencia (usada nos testes): tudo em localhost, dados em "data", sem token. */
    public AgenciaProperties(int id, int totalAgencias, int portaBase) {
        this(id, totalAgencias, portaBase, List.of("localhost"), "data", "");
    }

    /**
     * Regra de particionamento: id_conta % numero_de_agencias.
     */
    public int agenciaResponsavel(long idConta) {
        return (int) (idConta % totalAgencias);
    }

    /** URL base de uma agencia. Com um unico host configurado, ele vale para todas. */
    public String urlDaAgencia(int idAgencia) {
        String host = idAgencia < hosts.size() ? hosts.get(idAgencia) : hosts.get(0);
        return "http://" + host + ":" + (portaBase + idAgencia);
    }

    public boolean pertenceAEstaAgencia(long idConta) {
        return agenciaResponsavel(idConta) == id;
    }

    /** Lanca ParticaoInvalidaException se a conta nao pertencer a esta agencia. */
    public void validarParticaoOuLancar(long idConta) {
        if (!pertenceAEstaAgencia(idConta)) {
            throw new ParticaoInvalidaException(idConta, agenciaResponsavel(idConta));
        }
    }
}
