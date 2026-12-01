/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 1 (correcao apos revisao de codigo)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 *
 * Fonte unica de verdade para as rotas que NAO exigem JWT de usuario -
 * usada tanto por SecurityConfig (authorizeHttpRequests) quanto por
 * JwtAuthFilter (shouldNotFilter). Antes da correcao, essa lista existia
 * duplicada e independente nas duas classes, com risco de ficarem
 * dessincronizadas (uma rota liberada em uma config e nao na outra).
 */
package br.pucminas.labdamd.iceibank.agencia.config;

import java.util.List;

public final class SecurityPaths {

    public static final String LOGIN = "/auth/login";
    public static final String DESIGN_SYSTEM = "/design-system";

    /**
     * Sprint 3: mensagens do Bully trocadas ENTRE agencias (e lidas pelo app para mostrar a lider).
     * Agencias nao tem usuario/JWT entre si, entao estas rotas sao publicas - ver a pergunta 5.5.3.
     */
    public static final String BULLY = "/bully/**";

    public static final String DOIS_PC = "/2pc/**";

    /** Rotas sem JWT de usuario (as internas abaixo exigem o token compartilhado entre agencias). */
    public static final List<String> PUBLICAS = List.of(LOGIN, DESIGN_SYSTEM, BULLY, DOIS_PC);

    /** Sprint 4: so outras agencias chamam. GET /bully/lider fica de fora: o app precisa dele. */
    public static final List<String> INTERNAS = List.of("/bully/eleicao", "/bully/coordenador", DOIS_PC);

    private SecurityPaths() {
    }
}
