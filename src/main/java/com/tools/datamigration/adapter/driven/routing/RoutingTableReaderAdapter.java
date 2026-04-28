package com.tools.datamigration.adapter.driven.routing;

import com.tools.datamigration.core.domain.ExportRequest;
import com.tools.datamigration.core.domain.ExportSourceType;
import com.tools.datamigration.core.domain.MigrationException;
import com.tools.datamigration.core.port.driven.TableReaderPort;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;

/**
 * Composite adapter that routes an export request to the correct {@link TableReaderPort}
 * implementation based on {@link ExportRequest#getSourceType()}.
 */
public class RoutingTableReaderAdapter implements TableReaderPort {

    private final List<TableReaderPort> readers;

    public RoutingTableReaderAdapter(List<TableReaderPort> readers) {
        this.readers = readers;
    }

    /**
     * This adapter covers all source types via its delegate list.
     * Returning {@code null} signals that resolution is done at call time.
     */
    @Override
    public ExportSourceType sourceType() {
        return null; // routing adapter covers all types
    }

    @Override
    public void exportToCsv(ExportRequest request, OutputStream out)
            throws IOException, MigrationException {

        TableReaderPort delegate = readers.stream()
                .filter(r -> r.sourceType() == request.getSourceType())
                .findFirst()
                .orElseThrow(() -> new MigrationException(
                        "No export adapter registered for source type: " + request.getSourceType()));

        delegate.exportToCsv(request, out);
    }
}
