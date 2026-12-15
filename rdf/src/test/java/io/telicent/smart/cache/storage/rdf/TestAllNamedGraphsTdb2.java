/**
 * Copyright (C) Telicent Ltd
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.telicent.smart.cache.storage.rdf;

import org.apache.commons.io.FileUtils;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.core.*;
import org.apache.jena.sparql.exec.QueryExec;
import org.apache.jena.sparql.exec.QueryExecDatasetBuilder;
import org.apache.jena.system.Txn;
import org.apache.jena.tdb2.TDB2Factory;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import static io.telicent.smart.cache.storage.rdf.TestAllNamedGraphs.*;
import static org.testng.Assert.*;

/**
 * Tests that verify {@link AllNamedGraphs} behaves correctly with a TDB2 backed database and doesn't incur undue
 * performance penalties
 */
@SuppressWarnings("java:S125")
public class TestAllNamedGraphsTdb2 {

    private File dbDir;

    @BeforeMethod
    void setupTdb() throws IOException {
        this.dbDir = Files.createTempDirectory("tdb2").toFile();
    }

    @AfterMethod
    void teardownTdb() throws IOException {
        FileUtils.deleteDirectory(this.dbDir);
    }

    @DataProvider(name = "graphSizes")
    private static Object[][] graphSizes() {
        return new Object[][] {
                { 100 },
                { 10_000 },
                { 100_000 }
        };
    }

    @Test(dataProvider = "graphSizes")
    void givenTdb2Dataset_whenWrappingWithAllNamedGraphs_thenComputationCostIncurredOnce(int numGraphs) {
        // Given
        DatasetGraph dsg = TDB2Factory.connectDataset(dbDir.getAbsolutePath()).asDatasetGraph();
        try {
            addNamedGraphs(dsg, numGraphs);

            // When
            AllNamedGraphs ang = new AllNamedGraphs(dsg);

            // Then
            long start = System.currentTimeMillis();
            assertFalse(ang.isEmpty());
            long elapsed = System.currentTimeMillis() - start;
            //System.out.println("Initial Computation: " + elapsed);
            start = System.currentTimeMillis();
            assertEquals(ang.size(), numGraphs);
            //System.out.println("Subsequent Computation: " + (System.currentTimeMillis() - start));
            assertTrue(System.currentTimeMillis() - start <= elapsed);
        } finally {
            dsg.close();
        }
    }

    @Test(dataProvider = "graphSizes")
    void givenTdb2DatasetWithNoNamedGraphs_whenWrappingWithAllNamedGraphs_thenComputationCostIncurredOnce(
            int numTriples) {
        // Given
        DatasetGraph dsg = TDB2Factory.connectDataset(dbDir.getAbsolutePath()).asDatasetGraph();
        try {
            Txn.executeWrite(dsg, () -> {
                for (int i = 1; i <= numTriples; i++) {
                    dsg.add(Quad.defaultGraphIRI, SUBJECT, PREDICATE,
                            NodeFactory.createLiteralString(Integer.toString(i)));
                }
            });

            // When
            AllNamedGraphs ang = new AllNamedGraphs(dsg);

            // Then
            long start = System.currentTimeMillis();
            assertTrue(ang.isEmpty());
            long elapsed = System.currentTimeMillis() - start;
            //System.out.println("Initial Computation: " + elapsed);
            start = System.currentTimeMillis();
            assertEquals(ang.size(), 0);
            //System.out.println("Subsequent Computation: " + (System.currentTimeMillis() - start));
            assertTrue(System.currentTimeMillis() - start <= elapsed);
        } finally {
            dsg.close();
        }
    }

    @Test(dataProvider = "graphSizes")
    void givenTdb2DatasetWithNamedGraphs_whenWrappingWithAllNamedGraphs_thenQueryingOnlyDefaultGraphIncursNoPerformancePenalty(
            int numGraphs) {
        // Given
        DatasetGraph dsg = TDB2Factory.connectDataset(dbDir.getAbsolutePath()).asDatasetGraph();
        try {
            addNamedGraphs(dsg, numGraphs);
            Txn.executeWrite(dsg, () -> dsg.add(Quad.defaultGraphIRI, SUBJECT, PREDICATE, OBJECT));

            // When
            AllNamedGraphs ang = new AllNamedGraphs(dsg);
            DatasetGraphFilteredView dsgFiltered = new DatasetGraphFilteredView(dsg, null, ang);

            // Then
            Txn.executeRead(dsgFiltered, () -> {
                try (QueryExec qexec = QueryExecDatasetBuilder.create()
                                                              .dataset(dsgFiltered)
                                                              .query("ASK WHERE { ?s ?p ?o }")
                                                              .build()) {
                    long start = System.currentTimeMillis();
                    assertTrue(qexec.ask());
                    long elapsed = System.currentTimeMillis() - start;
                    assertTrue(elapsed < 1_000);
                    //System.out.println("Query took: " + elapsed);
                }
            });
        } finally {
            dsg.close();
        }
    }

    @Test
    void givenVeryLargeTdb2Dataset_whenWrappingWithAllNamedGraphs_thenComputationCostIncurredOnce() {
        // Given
        DatasetGraph dsg = TDB2Factory.connectDataset(dbDir.getAbsolutePath()).asDatasetGraph();
        try {
            // Generate 10_000_000 triples
            long start = System.currentTimeMillis();
            System.out.println("Generating very large test dataset...");
            Txn.executeWrite(dsg, () -> {
              for (int g = 1; g <= 10_000; g++) {
                  Node graph = NodeFactory.createURI("https://graphs/" + g);
                  for (int t = 1; t <= 1_000; t++) {
                      dsg.add(graph, SUBJECT, PREDICATE, NodeFactory.createLiteralString("object " + t));
                  }
              }
            });
            System.out.format("Generating very large test dataset complete in %,d milliseconds%n", System.currentTimeMillis() - start);

            // When
            AllNamedGraphs ang = new AllNamedGraphs(dsg);

            // Then
            start = System.currentTimeMillis();
            assertFalse(ang.isEmpty());
            long elapsed = System.currentTimeMillis() - start;
            //System.out.println("Initial Computation: " + elapsed);
            start = System.currentTimeMillis();
            assertEquals(ang.size(), 10_000);
            //System.out.println("Subsequent Computation: " + (System.currentTimeMillis() - start));
            assertTrue(System.currentTimeMillis() - start < elapsed);
        } finally {
            dsg.close();
        }
    }
}
