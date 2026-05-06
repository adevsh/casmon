package model

// Purpose: Declares metric source tags used by UI badges and poller emissions.

sealed class MetricSource {
    data object Cql : MetricSource()
    data object Jmx : MetricSource()
    data object Loki : MetricSource()
}
