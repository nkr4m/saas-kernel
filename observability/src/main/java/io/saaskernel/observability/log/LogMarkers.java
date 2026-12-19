package io.saaskernel.observability.log;

import org.slf4j.Marker;
import org.slf4j.MarkerFactory;

public final class LogMarkers {

    public static final Marker APP = MarkerFactory.getMarker("APP");
    public static final Marker PRODUCT = MarkerFactory.getMarker("PRODUCT");
    public static final Marker AUDIT = MarkerFactory.getMarker("AUDIT");
    public static final Marker CANONICAL = MarkerFactory.getMarker("CANONICAL_REQUEST");

    private LogMarkers() {}
}