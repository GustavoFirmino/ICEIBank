/*
 * Aluno: Gustavo Pessoa Firmino Duarte
 * Disciplina: Laboratorio de Desenvolvimento de Aplicacoes Moveis e Distribuidas
 * Projeto: ICEIBank - Sprint 4 - Parte A (testes das rotas internas)
 * OFFSET pessoal (2 ultimos digitos da matricula): 47
 */
package br.pucminas.labdamd.iceibank.agencia.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.*;

class TokenInternoFilterTest {

    private final TokenInternoFilter filtro = new TokenInternoFilter("segredo", new ObjectMapper());

    private boolean passou(String metodo, String caminho, String token, MockHttpServletResponse resposta)
            throws Exception {
        MockHttpServletRequest requisicao = new MockHttpServletRequest(metodo, caminho);
        requisicao.setServletPath(caminho);
        if (token != null) {
            requisicao.addHeader(TokenInternoFilter.CABECALHO, token);
        }
        MockFilterChain cadeia = new MockFilterChain();
        filtro.doFilter(requisicao, resposta, cadeia);
        return cadeia.getRequest() != null;
    }

    @Test
    void rotasInternasSemTokenOuComTokenErradoRecebem401() throws Exception {
        for (String rota : new String[]{"/bully/eleicao", "/bully/coordenador", "/2pc/coordenar", "/2pc/preparar",
                "/2pc/decidir", "/2pc/status/abc", "/2pc/transacoes"}) {
            for (String token : new String[]{null, "errado", ""}) {
                MockHttpServletResponse resposta = new MockHttpServletResponse();
                assertFalse(passou("POST", rota, token, resposta), rota);
                assertEquals(401, resposta.getStatus(), rota);
            }
        }
    }

    @Test
    void comOTokenCertoARotaInternaPassa() throws Exception {
        assertTrue(passou("POST", "/2pc/preparar", "segredo", new MockHttpServletResponse()));
    }

    @Test
    void consultaDaLiderContinuaPublicaParaOApp() throws Exception {
        assertTrue(passou("GET", "/bully/lider", null, new MockHttpServletResponse()));
    }

    @Test
    void semTokenConfiguradoAAgenciaNaoSobe() {
        assertThrows(IllegalStateException.class, () -> new TokenInternoFilter(" ", new ObjectMapper()));
    }
}
