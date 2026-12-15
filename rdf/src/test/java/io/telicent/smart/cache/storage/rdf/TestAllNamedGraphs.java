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

import org.apache.commons.collections4.IteratorUtils;
import org.apache.jena.atlas.lib.NotImplemented;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.core.*;
import org.apache.jena.system.Txn;
import org.testng.Assert;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.testng.Assert.*;

@SuppressWarnings("java:S5786")
public class TestAllNamedGraphs {
    static final Node SUBJECT = NodeFactory.createURI("https://s");
    static final Node PREDICATE = NodeFactory.createURI("https://p");
    static final Node OBJECT = NodeFactory.createLiteralString("object");
    public static final Node GRAPH_NAME = NodeFactory.createURI("https://example.org/graph");

    static void addNamedGraphs(DatasetGraph dsg, int numGraphs) {
        Txn.executeWrite(dsg, () -> {
            for (int i = 1; i <= numGraphs; i++) {
                dsg.add(graphName(i), SUBJECT, PREDICATE, OBJECT);
            }
        });
    }

    static void addNamedGraphsUniqueTriples(DatasetGraph dsg, int numGraphs) {
        Txn.executeWrite(dsg, () -> {
            for (int i = 1; i <= numGraphs; i++) {
                dsg.add(graphName(i), SUBJECT, PREDICATE,
                        NodeFactory.createLiteralDT(Integer.toString(i), XSDDatatype.XSDinteger));
            }
        });
    }

    static void verifyNamedGraphPresent(AllNamedGraphs ang, Node graph) {
        assertTrue(ang.contains(graph));
    }

    static Node graphName(int i) {
        return NodeFactory.createURI("https://graphs/" + i);
    }

    @Test
    void givenEmptyDataset_whenWrappingWithAllNamedGraphs_thenEmptyReported() {
        // Given
        DatasetGraph dsg = DatasetGraphFactory.empty();

        // When
        AllNamedGraphs ang = new AllNamedGraphs(dsg);

        // Then
        assertTrue(ang.isEmpty());
        assertEquals(ang.size(), 0);
    }

    @Test
    void givenDatasetWithDefaultGraphOnly_whenWrappingWithAllNamedGraphs_thenEmptyReported() {
        // Given
        DatasetGraph dsg = DatasetGraphFactory.create();
        dsg.add(Quad.defaultGraphIRI, SUBJECT, PREDICATE, OBJECT);

        // When
        AllNamedGraphs ang = new AllNamedGraphs(dsg);

        // Then
        assertTrue(ang.isEmpty());
        assertEquals(ang.size(), 0);
        assertFalse(ang.contains(Quad.defaultGraphIRI));
    }

    @Test
    void givenDatasetWithNamedGraphs_whenWrappingWithAllNamedGraphs_thenNamedGraphsListed() {
        // Given
        DatasetGraph dsg = DatasetGraphFactory.create();
        addNamedGraphs(dsg, 5);

        // When
        AllNamedGraphs ang = new AllNamedGraphs(dsg);

        // Then
        assertFalse(ang.isEmpty());
        assertEquals(ang.size(), 5L);
        for (int i = 1; i <= 5; i++) {
            verifyNamedGraphPresent(ang, graphName(i));
        }
    }

    @Test
    void givenDatasetWithSlowNamedGraphComputation_whenWrappingWithAllNamedGraphs_thenComputationCostIncurredOnce() {
        // Given
        DatasetGraph dsg = DatasetGraphFactory.create();
        addNamedGraphs(dsg, 10);

        // When
        AllNamedGraphs ang = new AllNamedGraphs(new DatasetSlowNamedGraphComputation(dsg));

        // Then
        long start = System.currentTimeMillis();
        assertFalse(ang.isEmpty());
        long elapsed = System.currentTimeMillis() - start;
        assertTrue(elapsed >= 3_000);
        start = System.currentTimeMillis();
        assertEquals(ang.size(), 10);
        elapsed = System.currentTimeMillis() - start;
        assertTrue(elapsed < 3_000);
    }

    @Test
    void givenAllNamedGraphs_whenAskedAboutDefaultOrUnionGraph_thenAnsweredWithoutListingGraphs() {
        // Given
        DatasetGraph dsg = DatasetGraphFactory.create();
        addNamedGraphs(dsg, 10);
        DatasetCountingGraphListings counting = new DatasetCountingGraphListings(dsg);
        AllNamedGraphs ang = new AllNamedGraphs(counting);

        // When and Then
        assertFalse(ang.contains(Quad.defaultGraphIRI));
        assertFalse(ang.contains(Quad.defaultGraphNodeGenerated));
        assertFalse(ang.contains(Quad.unionGraph));
        assertFalse(ang.contains(null));
        assertEquals(counting.listings, 0);

        // And a real named graph still triggers the (single) listing
        assertTrue(ang.contains(graphName(3)));
        assertFalse(ang.contains(graphName(11)));
        assertEquals(counting.listings, 1);
    }

    @Test
    void givenFilteredView_whenCreated_thenNamedGraphsNotListedUntilNeeded() {
        // Given
        DatasetGraph dsg = DatasetGraphFactory.create();
        addNamedGraphsUniqueTriples(dsg, 5);
        DatasetCountingGraphListings counting = new DatasetCountingGraphListings(dsg);

        // When: DatasetGraphFilteredView's constructor checks the visible graphs for the default graph
        DatasetGraph view = new DatasetGraphFilteredUnionView(counting, q -> true, new AllNamedGraphs(counting));

        // Then
        assertEquals(counting.listings, 1, "View creation should list named graphs exactly once");
        Txn.executeRead(view, () -> assertEquals(view.getGraph(graphName(2)).size(), 1));
        Txn.executeRead(view, () -> assertEquals(view.getUnionGraph().size(), 5));
    }

    private static final class DatasetCountingGraphListings extends DatasetGraphWrapper {
        private int listings = 0;

        DatasetCountingGraphListings(DatasetGraph dsg) {
            super(dsg);
        }

        @Override
        public Iterator<Node> listGraphNodes() {
            listings++;
            return super.listGraphNodes();
        }
    }

    private static final class DatasetSlowNamedGraphComputation extends DatasetGraphWrapper {

        DatasetSlowNamedGraphComputation(DatasetGraph dsg) {
            super(dsg);
        }

        @Override
        public Iterator<Node> listGraphNodes() {
            LockSupport.parkNanos(Duration.ofSeconds(3).toNanos());
            return super.listGraphNodes();
        }
    }

    @Test
    void givenFilteredDatasetViewWithAllNamedGraphsHavingSameTriple_whenAccessingUnionGraph_thenSingleTripleReturned() {
        // Given
        DatasetGraph dsgBase = DatasetGraphFactory.create();
        addNamedGraphs(dsgBase, 100);
        DatasetGraphFilteredView dsgFiltered = new DatasetGraphFilteredView(dsgBase, null, new AllNamedGraphs(dsgBase));

        // When
        Graph union = dsgFiltered.getUnionGraph();

        // Then
        assertEquals(union.size(), 1);
    }

    @Test
    void givenFilteredDatasetViewWithAllNamedGraphsHavingDifferentTriples_whenAccessingUnionGraph_thenAllTriplesReturned() {
        // Given
        DatasetGraph dsgBase = DatasetGraphFactory.create();
        addNamedGraphsUniqueTriples(dsgBase, 100);
        DatasetGraphFilteredView dsgFiltered = new DatasetGraphFilteredView(dsgBase, null, new AllNamedGraphs(dsgBase));

        // When
        Graph union = dsgFiltered.getUnionGraph();

        // Then
        assertEquals(union.size(), 100);
    }

    @Test
    void givenFilteredDatasetViewWithAllNamedGraphsAndNegativeQuadFilter_whenAccessingUnionGraph_thenNoTriplesReturned() {
        // Given
        DatasetGraph dsgBase = DatasetGraphFactory.create();
        addNamedGraphsUniqueTriples(dsgBase, 50);
        DatasetGraphFilteredView dsgFiltered =
                new DatasetGraphFilteredView(dsgBase, q -> false, new AllNamedGraphs(dsgBase));

        // When
        Graph union = dsgFiltered.getUnionGraph();

        // Then
        assertEquals(union.size(), 0);
    }

    @Test
    void givenFilteredDatasetViewWithAllNamedGraphsHavingSameTriple_whenFindingWithUnionGraphNode_thenSingleTripleReturned() {
        // Given
        DatasetGraph dsgBase = DatasetGraphFactory.create();
        addNamedGraphs(dsgBase, 100);
        DatasetGraphFilteredView dsgFiltered = new DatasetGraphFilteredView(dsgBase, null, new AllNamedGraphs(dsgBase));

        // When and Then
        assertEquals(dsgFiltered.stream(Quad.unionGraph, Node.ANY, Node.ANY, Node.ANY).count(), 1);
    }

    @Test
    void givenFilteredDatasetViewWithAllNamedGraphsAndUnionGraphExcludingQuadFilter_whenFindingWithUnionGraphNode_thenNoTriplesReturned() {
        // Given
        DatasetGraph dsgBase = DatasetGraphFactory.create();
        addNamedGraphsUniqueTriples(dsgBase, 50);
        DatasetGraphFilteredView dsgFiltered =
                new DatasetGraphFilteredView(dsgBase, q -> !Quad.isUnionGraph(q.getGraph()),
                                             new AllNamedGraphs(dsgBase));

        // When and Then
        // This returns nothing because DatasetGraphFilteredView doesn't return the original quads when accessing the
        // union graph this way and reports every quad as originating directly from the union graph which causes the
        // filter to fail
        assertEquals(dsgFiltered.stream(Quad.unionGraph, Node.ANY, Node.ANY, Node.ANY).count(), 0);
    }

    @Test
    void givenFilteredDatasetUnionViewWithAllNamedGraphsAndUnionGraphExcludingQuadFilter_whenFindingWithUnionGraphNode_thenUniqueTriplesReturned() {
        // Given
        DatasetGraph dsgBase = DatasetGraphFactory.create();
        addNamedGraphsUniqueTriples(dsgBase, 50);
        DatasetGraphFilteredView dsgFiltered =
                new DatasetGraphFilteredUnionView(dsgBase, q -> !Quad.isUnionGraph(q.getGraph()),
                                                  new AllNamedGraphs(dsgBase));

        // When and Then
        // This returns everything because DatasetGraphFilteredUnionView correctly honours union default graph mode and
        // routes the calls in such a way that the quad filter sees the original quads with their real origin graph and
        // thus the filter allows them
        assertEquals(dsgFiltered.stream(Quad.unionGraph, Node.ANY, Node.ANY, Node.ANY).count(), 50);
    }

    private static Consumer<AllNamedGraphs> consumer(Consumer<AllNamedGraphs> ang) {
        return ang;
    }

    @DataProvider(name = "unimplemented")
    private static Object[][] unimplemented() {
        return new Object[][] {
                { consumer(ang -> ang.add(Quad.defaultGraphIRI)) },
                { consumer(ang -> ang.remove(Quad.defaultGraphIRI)) },
                { consumer(ang -> ang.addAll(Collections.emptyList())) },
                { consumer(ang -> ang.removeAll(List.of(Quad.defaultGraphIRI))) },
                { consumer(ang -> ang.retainAll(List.of(Quad.defaultGraphIRI))) },
                { consumer(AllNamedGraphs::clear) }
        };
    }

    @Test(dataProvider = "unimplemented")
    public void givenAllNamedGraphs_whenCallingUnimplementedMethod_thenNotImplemented(
            Consumer<AllNamedGraphs> consumer) {
        // Given
        AllNamedGraphs ang = new AllNamedGraphs(DatasetGraphFactory.empty());

        // When and Then
        Assert.assertThrows(NotImplemented.class, () -> consumer.accept(ang));
    }

    @Test
    public void givenDatasetThatHasBadGraphNames_whenAllNamedGraphsIterated_thenBadNamesHidden() {
        // Given
        DatasetGraph dsg = mock(DatasetGraph.class);
        List<Node> names = new ArrayList<>();
        names.add(Quad.defaultGraphIRI);
        names.add(null);
        names.add(GRAPH_NAME);
        when(dsg.listGraphNodes()).thenReturn(names.iterator());

        // When
        AllNamedGraphs ang = new AllNamedGraphs(dsg);

        // Then
        List<Node> reported = IteratorUtils.toList(ang.iterator());
        Assert.assertEquals(reported.size(), 1);
        Assert.assertEquals(reported, List.of(GRAPH_NAME));
        Assert.assertTrue(ang.containsAll(List.of(GRAPH_NAME)));
        Assert.assertFalse(ang.containsAll(List.of(GRAPH_NAME, Quad.defaultGraphIRI)));
    }

    @Test
    public void givenNonNamedGraphNames_whenAllNamedGraphContains_thenFalse() {
        // Given
        AllNamedGraphs ang = new AllNamedGraphs(DatasetGraphFactory.empty());

        // When and Then
        Assert.assertFalse(ang.contains(Quad.defaultGraphIRI));
        Assert.assertFalse(ang.contains(Quad.unionGraph));
        Assert.assertFalse(ang.contains(null));
        Assert.assertFalse(ang.contains(new Object()));
    }

    @Test
    public void givenGraphNames_whenConvertingToArray_thenOk() {
        // Given
        List<Node> names = List.of(GRAPH_NAME, NodeFactory.createURI("https://example.org/another-graph"),
                                   NodeFactory.createURI("urn:test:graph"));
        DatasetGraph dsg = mock(DatasetGraph.class);
        when(dsg.listGraphNodes()).thenReturn(names.iterator());

        // When
        AllNamedGraphs ang = new AllNamedGraphs(dsg);
        Object[] rawNamesArray = ang.toArray();
        Node[] nodeNamesArray = ang.toArray(new Node[0]);

        // Then
        Assert.assertEquals(rawNamesArray.length, 3);
        Assert.assertEquals(nodeNamesArray.length, 3);
        for (int i = 0; i < names.size(); i++) {
            Node expected = names.get(i);
            Assert.assertEquals(rawNamesArray[i], expected, "Wrong graph at raw array index " + i);
            Assert.assertEquals(nodeNamesArray[i], expected, "Wrong graph at node array index " + i);
        }
    }

    @Test
    public void givenDatasetThatCantListGraphs_whenUsedWithAllNamedGraphs_thenEmpty() {
        // Given
        DatasetGraph dsg = mock(DatasetGraph.class);
        when(dsg.listGraphNodes()).thenReturn(null);

        // When
        AllNamedGraphs ang = new AllNamedGraphs(dsg);

        // Then
        Assert.assertEquals(ang.size(), 0);
        Assert.assertTrue(ang.isEmpty());
        Assert.assertFalse(ang.contains(GRAPH_NAME));
    }
}
