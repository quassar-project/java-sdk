package tests;

import io.quassar.reader.adapters.TextSource;
import org.junit.jupiter.api.Test;
import io.quassar.reader.domain.ModelReader;
import io.quassar.reader.model.Model;
import io.quassar.reader.model.Mogram;
import io.quassar.reader.model.Value;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModelReaderTest {
	@Test
	void readsAllSemicolonStatementsAndExcludesDirectives() throws Exception {
		Model model = TestResources.model("normalization/statements.tara");
		assertThat(model.mograms()).extracting(Mogram::identifier).containsExactly("Purchase", "Secondary", "Third");
		Mogram workflow = model.get("Purchase");
		assertThat(workflow.property("use").asBoolean()).isTrue();
		assertThat(workflow.property("note").asString()).isEqualTo("use Common; this > that");
		assertThat(workflow.children()).extracting(Mogram::identifier).containsExactly("Validate", "Dispatch", "Notify", "Debug");
		assertThat(model.get("Purchase.Notify").children()).extracting(Mogram::identifier).containsExactly("Send", "Audit");
		assertThat(model.get("Purchase.Debug").property("retries").asNumber()).isEqualByComparingTo("3");
		assertThat(model.get("Purchase.Debug").property("enabled").asBoolean()).isTrue();
	}

	@Test
	void doesNotDiscardUseAsAFormerDirective() throws Exception {
		var model = new ModelReader().read(new TextSource(List.of("dsl example\nuse Common\n")).open());
		assertThat(model.mograms()).hasSize(1);
		assertThat(model.get("Common").type()).isEqualTo("use");
	}

	@Test
	void readsTheCompleteLibrary() throws Exception {
		Model model = TestResources.model("library.tara");
		assertThat(model.mograms()).hasSize(4);
		assertThat(model.allMograms()).hasSize(13);
		assertThat(model.get("DonQuixote").children()).hasSize(3);
	}

	@Test
	void preservesQuotedSeparators() throws Exception {
		Mogram book = TestResources.model("library.tara").get("DonQuixote");
		assertThat(book.property("summary")).isEqualTo(new Value.Text("a > b, // c = d"));
	}

	@Test
	void readsUnnamedAndInlineMograms() throws Exception {
		Model model = TestResources.model("library.tara");
		assertThat(model.get("Subjects").children().get(0).identifier()).isNotBlank();
		assertThat(model.get("Recommendations").children().get(1).children().get(0).type())
			.isEqualTo("Transform");
		assertThat(model.get("Recommendations").children().get(0).property("isbn"))
			.isInstanceOf(Value.Empty.class);
	}

	@Test
	void readsPropertiesFromConstructorAndInlineBody() throws Exception {
		Mogram book = TestResources.model("inline-properties.tara").get("PocketEdition");
		assertThat(book.properties()).hasSize(4);
		assertThat(book.properties().get(0).name()).isNull();
		assertThat(book.property("title")).isEqualTo(new Value.Text("Title"));
	}

	@Test
	void readsTabIndentedSiblings() throws Exception {
		Mogram book = TestResources.model("tab-indentation.tara").get("PocketEdition");
		assertThat(book.children()).extracting(Mogram::identifier)
			.containsExactly("FirstEdition", "SecondEdition");
	}

	@Test
	void leavesTheSuppliedStreamOpen() throws Exception {
		byte[] content;
		try (InputStream input = new TextSource(List.of(TestResources.text("library.tara"))).open()) {
			content = input.readAllBytes();
		}
		try (TrackingInputStream input = new TrackingInputStream(content)) {
			assertThat(new ModelReader().read(input).mograms()).hasSize(4);
			assertThat(input.closed).isFalse();
		}
	}

	@Test
	void propagatesReadFailures() {
		InputStream input = new InputStream() {
			@Override
			public int read() throws IOException {
				throw new IOException("read failed");
			}
		};
		assertThatThrownBy(() -> new ModelReader().read(input))
			.isInstanceOf(IOException.class).hasMessage("read failed");
	}

	private static final class TrackingInputStream extends ByteArrayInputStream {
		private boolean closed;

		private TrackingInputStream(byte[] bytes) {
			super(bytes);
		}

		@Override
		public void close() throws IOException {
			closed = true;
			super.close();
		}
	}
}
