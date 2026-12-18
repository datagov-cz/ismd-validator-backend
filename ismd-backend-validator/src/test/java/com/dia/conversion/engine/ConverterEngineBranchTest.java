package com.dia.conversion.engine;

import com.dia.conversion.reader.archi.ArchiReader;
import com.dia.conversion.reader.ea.EnterpriseArchitectReader;
import com.dia.conversion.reader.excel.ExcelReader;
import com.dia.conversion.reader.ssp.SSPReader;
import com.dia.conversion.transformer.OFNDataTransformer;
import com.dia.enums.FileFormat;
import com.dia.exception.JsonExportException;
import com.dia.exception.TurtleExportException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/** Every export adapter refuses a missing transformation result before touching the transformer. */
class ConverterEngineBranchTest {

    private final OFNDataTransformer transformer = mock(OFNDataTransformer.class);
    private final ConverterEngine engine = new ConverterEngine(transformer, mock(ArchiReader.class),
            mock(EnterpriseArchitectReader.class), mock(ExcelReader.class), mock(SSPReader.class));

    @ParameterizedTest
    @CsvSource({"ARCHI_XML, Archi", "XLSX, Excel", "XMI, EA", "SSP, SSP"})
    void jsonExport_withoutTransformationResult(FileFormat format, String label) {
        assertThatThrownBy(() -> engine.exportToJson(format, null))
                .isInstanceOf(JsonExportException.class)
                .hasMessage(label + " transformation result is not available.");
        verifyNoInteractions(transformer);
    }

    @ParameterizedTest
    @CsvSource({"ARCHI_XML, Archi", "XLSX, Excel", "XMI, EA", "SSP, SSP"})
    void turtleExport_withoutTransformationResult(FileFormat format, String label) {
        assertThatThrownBy(() -> engine.exportToTurtle(format, null))
                .isInstanceOf(TurtleExportException.class)
                .hasMessage(label + " transformation result is not available.");
        verifyNoInteractions(transformer);
    }
}
