package co.alumbrado.reportes.dominio;

import java.util.Objects;
import java.util.random.RandomGenerator;
import java.util.regex.Pattern;

/**
 * Código que recibe quien reporta, por ejemplo AP-2026-7F3K9Q. No es consecutivo: seis caracteres al azar,
 * para que no se pueda adivinar el radicado de otra persona (RF-04, glosario).
 */
public record Radicado(String valor) {

    private static final Pattern FORMATO = Pattern.compile("^AP-\\d{4}-[0-9A-Z]{6}$");
    // Sin I ni O, que se confunden con 1 y 0 cuando la persona dicta el radicado por teléfono.
    private static final char[] ALFABETO = "0123456789ABCDEFGHJKLMNPQRSTUVWXYZ".toCharArray();

    public Radicado {
        Objects.requireNonNull(valor, "radicado");
        if (!esValido(valor)) {
            throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS", "El radicado no tiene el formato AP-AAAA-XXXXXX.", valor);
        }
    }

    public static boolean esValido(String valor) {
        return valor != null && FORMATO.matcher(valor).matches();
    }

    /** Usar un generador criptográfico (SecureRandom) en producción. */
    public static Radicado generar(int anio, RandomGenerator azar) {
        StringBuilder sb = new StringBuilder("AP-").append(anio).append('-');
        for (int i = 0; i < 6; i++) {
            sb.append(ALFABETO[azar.nextInt(ALFABETO.length)]);
        }
        return new Radicado(sb.toString());
    }

    @Override
    public String toString() {
        return valor;
    }
}
