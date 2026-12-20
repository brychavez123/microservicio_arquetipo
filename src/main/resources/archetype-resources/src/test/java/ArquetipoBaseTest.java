#set( $dollar = '$' )
package ${package};

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import ${package}.controller.InfoController;
import ${package}.exception.AccesoDenegadoException;
import ${package}.exception.ConflictoException;
import ${package}.exception.RecursoNoEncontradoException;
import ${package}.model.Rol;
import ${package}.model.Usuario;
import ${package}.repository.UsuarioRepository;
import ${package}.security.SecurityConfig;
import ${package}.security.UsuarioActual;
import ${package}.security.UsuarioDetailsService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

/**
 * Pruebas de las clases que entrega el arquetipo (seguridad, manejo de errores e /api/info).
 * Cada microservicio generado parte con estas pruebas y agrega las de su propia lógica de negocio.
 */
@WebMvcTest(controllers = InfoController.class)
@Import({ SecurityConfig.class, ArquetipoBaseTest.ControladorDePrueba.class })
class ArquetipoBaseTest {

    /** Controlador solo de prueba: provoca cada error para verificar el GlobalExceptionHandler. */
    @RestController
    static class ControladorDePrueba {

        record Cuerpo(@NotBlank(message = "El nombre es obligatorio") String nombre) {
        }

        @GetMapping("/prueba/error/{tipo}")
        String error(@PathVariable String tipo) {
            switch (tipo) {
                case "no-encontrado" -> throw new RecursoNoEncontradoException("No existe");
                case "conflicto" -> throw new ConflictoException("Ya existe");
                case "acceso" -> throw new AccesoDenegadoException("Sin permiso");
                case "integridad" -> throw new DataIntegrityViolationException("FK");
                default -> throw new IllegalStateException("boom");
            }
        }

        @GetMapping("/prueba/numero/{id}")
        Long numero(@PathVariable Long id) {
            return id;
        }

        @GetMapping("/prueba/parametro")
        String parametro(@RequestParam String q) {
            return q;
        }

        @PostMapping("/prueba/cuerpo")
        String cuerpo(@Valid @RequestBody Cuerpo cuerpo) {
            return cuerpo.nombre();
        }
    }

    @Autowired
    private MockMvc mvc;

    @Test
    void infoEsPublico() throws Exception {
        mvc.perform(get("/api/info")).andExpect(status().isOk()).andExpect(jsonPath("${dollar}.estado").value("OK"));
    }

    @Test
    void sinLoginDevuelve401EnJson() throws Exception {
        mvc.perform(get("/prueba/numero/1")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("${dollar}.status").value(401));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void erroresDeNegocio() throws Exception {
        mvc.perform(get("/prueba/error/no-encontrado")).andExpect(status().isNotFound());
        mvc.perform(get("/prueba/error/conflicto")).andExpect(status().isConflict());
        mvc.perform(get("/prueba/error/acceso")).andExpect(status().isForbidden());
        mvc.perform(get("/prueba/error/integridad")).andExpect(status().isConflict());
        mvc.perform(get("/prueba/error/otro")).andExpect(status().isInternalServerError());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void erroresDeLaPeticion() throws Exception {
        mvc.perform(get("/prueba/numero/abc")).andExpect(status().isBadRequest());
        mvc.perform(get("/prueba/parametro")).andExpect(status().isBadRequest());
        mvc.perform(post("/prueba/cuerpo").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("${dollar}.detalles.nombre").exists());
        mvc.perform(post("/prueba/cuerpo").contentType(MediaType.APPLICATION_JSON).content("{malo"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/prueba/numero/1")).andExpect(status().isMethodNotAllowed());
        mvc.perform(get("/prueba/no-existe")).andExpect(status().isNotFound());
    }

    // ---------- UsuarioActual y UsuarioDetailsService ----------

    private static Usuario usuario(String email, String rol) {
        Rol r = new Rol();
        ReflectionTestUtils.setField(r, "nombre", rol);
        Usuario u = new Usuario();
        ReflectionTestUtils.setField(u, "id", 1L);
        ReflectionTestUtils.setField(u, "email", email);
        ReflectionTestUtils.setField(u, "password", "hash");
        ReflectionTestUtils.setField(u, "rol", r);
        return u;
    }

    private static Authentication auth(String email, String rol) {
        return new UsernamePasswordAuthenticationToken(email, "x", List.of(new SimpleGrantedAuthority("ROLE_" + rol)));
    }

    @Test
    void usuarioActual() {
        UsuarioRepository repo = mock(UsuarioRepository.class);
        Usuario mod = usuario("mod@foro.cl", "MODERADOR");
        when(repo.findByEmailIgnoreCase("mod@foro.cl")).thenReturn(Optional.of(mod));
        UsuarioActual actual = new UsuarioActual(repo);

        assertThat(actual.obtener(auth("mod@foro.cl", "MODERADOR"))).isSameAs(mod);
        assertThat(actual.esAdmin(auth("a@foro.cl", "ADMIN"))).isTrue();
        assertThat(actual.puedeModerar(auth("mod@foro.cl", "MODERADOR"))).isTrue();
        assertThat(actual.puedeModerar(auth("u@foro.cl", "USUARIO"))).isFalse();
        assertThat(actual.puedeModerar(null)).isFalse();
        Authentication otro = auth("otro@foro.cl", "USUARIO");
        assertThatThrownBy(() -> actual.obtener(otro)).isInstanceOf(RecursoNoEncontradoException.class);
    }

    @Test
    void usuarioDetailsService() {
        UsuarioRepository repo = mock(UsuarioRepository.class);
        when(repo.findByEmailIgnoreCase("mod@foro.cl")).thenReturn(Optional.of(usuario("mod@foro.cl", "moderador")));
        UsuarioDetailsService service = new UsuarioDetailsService(repo);

        assertThat(service.loadUserByUsername("mod@foro.cl").getAuthorities())
                .extracting("authority").containsExactly("ROLE_MODERADOR");
        assertThatThrownBy(() -> service.loadUserByUsername("no@foro.cl"))
                .isInstanceOf(UsernameNotFoundException.class);
    }
}
