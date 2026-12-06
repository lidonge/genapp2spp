// Based on IBM CICS GENAPP. Copyright IBM Corp. 2011, 2020.
// SPDX-License-Identifier: EPL-2.0
package pilot.oracle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import free.cobol2java.java.AccessStatusSink;
import free.cobol2java.java.CellValue;
import free.cobol2java.java.QueueAccessService;
import free.cobol2java.java.ResourceLockAccessService;
import java.sql.Connection;
import java.sql.SQLException;
import pilot.CustomerMenuArea;
import pilot.PilotFixture;
import pilot.oracle.models.Lgcmarea;

final class OracleCustomerMenu implements QueueAccessService, ResourceLockAccessService {
    private final JsonNode request;
    private final ArrayNode replies;
    private final Connection database;
    private int receives;

    OracleCustomerMenu(JsonNode request, ArrayNode replies, Connection database) {
        this.request = request;
        this.replies = replies;
        this.database = database;
    }

    void receive(CellValue map) {
        var fields = CustomerMenuArea.requestFields(request.required(receives++ == 0 ? "menu" : "edit"));
        map.characters(3, 10, fields.required("customerNumber").asText(), false);
        map.characters(182, 1, fields.required("option").asText(), false);
        map.initialize(186, 40);
        for (var contact : CustomerMenuArea.Contact.values()) {
            map.characters(contact.mapOffset, contact.width, fields.required(contact.field).asText(), false);
        }
    }

    void send(CellValue map) {
        replies.add(CustomerMenuArea.mapFields(map::state));
    }

    static void replaceLowValues(Lgcmarea area) {
        byte[] payload = area.caRequestSpecific.$cobolBytes();
        for (int index = 0; index < payload.length; index++) {
            if (payload[index] == 0) {
                payload[index] = ' ';
            }
        }
        area.caRequestSpecific.$cobolBytes(payload);
    }

    static String queueRecord(String label, long id) {
        return label + PilotFixture.digits(id, 10);
    }

    @Override
    public Object readTs(Object queue, Object item, Object length, AccessStatusSink status) {
        try (var read = database.prepareStatement("SELECT RECORD_TEXT FROM GENACNTL WHERE ITEM_NUMBER = ?")) {
            read.setInt(1, ((Number) item).intValue());
            try (var records = read.executeQuery()) {
                if (records.next()) {
                    status.publish(0, 0);
                    return CustomerMenuArea.fixed(records.getString(1), 80);
                }
            }
            status.publish(26, 0); // ITEMERR stops the generated scan.
            return null;
        } catch (SQLException failure) {
            throw new IllegalStateException("GENACNTL READQ", failure);
        }
    }

    @Override
    public void writeTs(Object queue, Object value, Object length, Object item, AccessStatusSink status) {
        String text = CustomerMenuArea.fixed(value.toString(), ((Number) length).intValue());
        String sql = item == null
            ? "INSERT INTO GENACNTL SELECT COALESCE(MAX(ITEM_NUMBER), 0) + 1, ? FROM GENACNTL"
            : "UPDATE GENACNTL SET RECORD_TEXT = ? WHERE ITEM_NUMBER = ?";
        try (var write = database.prepareStatement(sql)) {
            write.setString(1, text);
            if (item != null) {
                write.setInt(2, ((Number) item).intValue());
            }
            status.publish(write.executeUpdate() == 1 ? 0 : 26, 0);
        } catch (SQLException failure) {
            throw new IllegalStateException("GENACNTL WRITEQ", failure);
        }
    }

    @Override
    public void acquire(Object resource, Object length, AccessStatusSink status) {
        status.publish(0, 0); // Each fixture owns its H2 database and runs serially.
    }

    @Override
    public void release(Object resource, Object length, AccessStatusSink status) {
        status.publish(0, 0);
    }

    @Override
    public boolean dispatchControlFlow(AccessStatusSink status) {
        return false; // GENACNTL callers consume RESP; the fixture supplies every request.
    }

    @Override
    public void writeTd(Object queue, Object value, Object length, AccessStatusSink status) {
        throw new UnsupportedOperationException("WRITEQ TD");
    }

    @Override
    public void deleteTs(Object queue, AccessStatusSink status) {
        throw new UnsupportedOperationException("DELETEQ TS");
    }
}
