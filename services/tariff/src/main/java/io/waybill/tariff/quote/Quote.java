package io.waybill.tariff.quote;

import java.math.BigDecimal;
import java.util.List;

record Quote(long tariffVersion, List<Line> lines) {

    record Line(int lineNo, BigDecimal ratePercent, BigDecimal dutyAmount) {}
}
