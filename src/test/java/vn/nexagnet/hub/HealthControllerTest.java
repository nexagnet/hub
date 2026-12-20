package vn.nexagnet.hub;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class HealthControllerTest {

    @Test
    void trả200KhiNốiĐượcCơSởDữLiệu() throws Exception {
        DataSource ds = Mockito.mock(DataSource.class);
        Connection c = Mockito.mock(Connection.class);
        Mockito.when(ds.getConnection()).thenReturn(c);
        Mockito.when(c.isValid(2)).thenReturn(true);

        assertEquals(200, new HealthController(ds).healthz().getStatusCode().value());
    }

    @Test
    void trả503KhiMấtCơSởDữLiệuVàKhôngLộLỗi() throws Exception {
        DataSource ds = Mockito.mock(DataSource.class);
        Mockito.when(ds.getConnection()).thenThrow(new SQLException("jdbc:postgresql://secret-host"));

        var res = new HealthController(ds).healthz();
        assertEquals(503, res.getStatusCode().value());
        assertEquals("db-down", res.getBody());
    }
}
