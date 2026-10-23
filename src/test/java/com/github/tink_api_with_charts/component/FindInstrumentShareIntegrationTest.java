package com.github.tink_api_with_charts.component;

import com.github.tink_api_with_charts.component.instrument.FindInstrumentEtf;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(FindInstrumentEtf.class) // чтобы можно было внедрить бин напрямую
class FindInstrumentShareIntegrationTest {

    @Autowired
    private FindInstrumentEtf findInstrument;

    @Test
    void test() {

    }

    @Test
    void printTradableApiInstruments() {
    }

    @Test
    void exportTradableInstrumentsToCsv() {
        findInstrument.exportTradableInstrumentsToCsv();
    }
}