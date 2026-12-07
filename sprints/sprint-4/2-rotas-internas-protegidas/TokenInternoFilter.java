/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte A (rotas internas protegidas)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.auth;

import br.pucminas.labdamd.iceibank.agencia.common.ErroResponse;
import br.pucminas.labdamd.iceibank.agencia.config.SecurityPaths;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Protege as rotas que so outras agencias deveriam chamar (Bully e 2PC): exige o segredo
 * compartilhado no cabecalho x-token-interno. Nao usa o JWT de usuario - quem chama aqui e um
 * servico, nao uma pessoa.
 */
public class TokenInternoFilter extends OncePerRequestFilter {

    public static final String CABECALHO = "x-token-interno";

    private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();

    private final byte[] tokenEsperado;
    private final ObjectMapper objectMapper;

    public TokenInternoFilter(String tokenInterno, ObjectMapper objectMapper) {
        if (tokenInterno == null || tokenInterno.isBlank()) {
            throw new IllegalStateException(
                    "Defina TOKEN_INTERNO (segredo compartilhado entre as agencias) antes de subir a agencia.");
        }
        this.tokenEsperado = tokenInterno.getBytes(StandardCharsets.UTF_8);
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String caminho = request.getServletPath();
        return SecurityPaths.INTERNAS.stream().noneMatch(padrao -> PATH_MATCHER.match(padrao, caminho));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String recebido = request.getHeader(CABECALHO);
        // comparacao em tempo constante: o tempo de resposta nao revela quantos caracteres acertaram
        if (recebido == null || !MessageDigest.isEqual(tokenEsperado, recebido.getBytes(StandardCharsets.UTF_8))) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write(objectMapper.writeValueAsString(
                    new ErroResponse("Token interno ausente ou invalido.")));
            return;
        }
        filterChain.doFilter(request, response);
    }
}
