package co.alumbrado.reportes.dominio;

/** Tipos de falla. Los de riesgo eléctrico son EMERGENCIA y se avisan de inmediato al supervisor. */
public enum TipoFalla {
    APAGADA(false),
    INTERMITENTE(false),
    ENCENDIDA_DE_DIA(false),
    POSTE_CAIDO(true),
    CABLES_EXPUESTOS(true),
    CHISPAS(true),
    OTRA(false);

    private final boolean riesgoElectrico;

    TipoFalla(boolean riesgoElectrico) {
        this.riesgoElectrico = riesgoElectrico;
    }

    public boolean tieneRiesgoElectrico() {
        return riesgoElectrico;
    }
}
