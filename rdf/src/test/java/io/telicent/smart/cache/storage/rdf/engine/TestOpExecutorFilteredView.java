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
package io.telicent.smart.cache.storage.rdf.engine;

import org.apache.jena.atlas.iterator.Iter;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.algebra.op.OpDatasetNames;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.sparql.core.Var;
import org.apache.jena.sparql.engine.ExecutionContext;
import org.apache.jena.sparql.engine.QueryIterator;
import org.apache.jena.sparql.engine.binding.Binding;
import org.apache.jena.sparql.engine.iterator.QueryIterPlainWrapper;
import org.apache.jena.sparql.util.Context;
import org.apache.jena.sys.JenaSystem;
import org.jspecify.annotations.NonNull;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class TestOpExecutorFilteredView {

    static {
        JenaSystem.init();
    }

    private static final Node GRAPH_A = NodeFactory.createURI("https://example.org/graphs/a");
    private static final Node GRAPH_B = NodeFactory.createURI("https://example.org/graphs/b");

    @Test
    public void givenPreBoundGraphVariable_whenExecutingDatasetNames_thenOnlyVisibleGraphsAreReturned() {
        // Given
        DatasetGraph dsg = mock(DatasetGraph.class);
        when(dsg.contains(eq(GRAPH_A), any(), any(), any())).thenReturn(true);
        when(dsg.contains(eq(GRAPH_B), any(), any(), any())).thenReturn(false);
        when(dsg.listGraphNodes()).thenReturn(List.of(GRAPH_A, GRAPH_B).iterator());
        ExecutionContext context = mockContext(dsg);
        Var g = Var.alloc("g");
        Binding visibleGraphBinding = mockBinding(g, GRAPH_A);
        Binding hiddenGraphBinding = mockBinding(g, GRAPH_B);
        OpDatasetNames op = new OpDatasetNames(g);
        QueryIterator input = QueryIterPlainWrapper.create(Iter.iter(List.of(visibleGraphBinding, hiddenGraphBinding)));

        // When
        OpExecutorFilteredView executor = new OpExecutorFilteredView(context);
        QueryIterator graphNames = executor.execute(op, input);
        List<Binding> results = Iter.toList(graphNames);

        // Then
        Assert.assertEquals(results.size(), 1);
        Assert.assertTrue(results.contains(visibleGraphBinding));
    }

    private static  Binding mockBinding(Var var, Node value) {
        Binding binding = mock(Binding.class);
        when(binding.get(var)).thenReturn(value);
        return binding;
    }

    @Test
    public void givenPreBoundGraphVariableToNonGraphName_whenExecutingDatasetNames_thenNothingReturned() {
        // Given
        DatasetGraph dsg = mock(DatasetGraph.class);
        when(dsg.contains(any(), any(), any(), any())).thenReturn(false);
        when(dsg.listGraphNodes()).thenReturn(List.of(GRAPH_A, GRAPH_B).iterator());
        ExecutionContext context = mockContext(dsg);
        Var g = Var.alloc("g");
        Binding nonGraphBinding = mockBinding(g, GRAPH_A);
        OpDatasetNames op = new OpDatasetNames(g);
        QueryIterator input = QueryIterPlainWrapper.create(Iter.singletonIter(nonGraphBinding));

        // When
        OpExecutorFilteredView executor = new OpExecutorFilteredView(context);
        QueryIterator graphNames = executor.execute(op, input);
        List<Binding> results = Iter.toList(graphNames);

        // Then
        Assert.assertEquals(results.size(), 0);
        Assert.assertTrue(results.isEmpty());
    }

    @Test
    public void givenPreBoundGraphVariableToSpecialGraphName_whenExecutingDatasetNames_thenNothingReturned() {
        // Given
        DatasetGraph dsg = mock(DatasetGraph.class);
        when(dsg.contains(any(), any(), any(), any())).thenReturn(true);
        when(dsg.listGraphNodes()).thenReturn(List.of(GRAPH_A, GRAPH_B).iterator());
        ExecutionContext context = mockContext(dsg);
        Var g = Var.alloc("g");
        Binding defaultGraphBinding = mockBinding(g, Quad.defaultGraphIRI);
        Binding unionGraphBinding = mockBinding(g, Quad.unionGraph);
        OpDatasetNames op = new OpDatasetNames(g);
        QueryIterator input = QueryIterPlainWrapper.create(Iter.iter(List.of(defaultGraphBinding, unionGraphBinding)));

        // When
        OpExecutorFilteredView executor = new OpExecutorFilteredView(context);
        QueryIterator graphNames = executor.execute(op, input);
        List<Binding> results = Iter.toList(graphNames);

        // Then
        Assert.assertEquals(results.size(), 0);
        Assert.assertTrue(results.isEmpty());
    }

    @Test
    public void givenPreBoundGraphVariableToGraphWithNoVisibleTriples_whenExecutingDatasetNames_thenNothingReturned() {
        // Given
        DatasetGraph dsg = mock(DatasetGraph.class);
        when(dsg.contains(any(), any(), any(), any())).thenReturn(false);
        when(dsg.listGraphNodes()).thenReturn(List.of(GRAPH_A, GRAPH_B).iterator());
        ExecutionContext context = mockContext(dsg);
        Var g = Var.alloc("g");
        Binding noVisibleTriplesGraphBinding = mockBinding(g, GRAPH_A);
        OpDatasetNames op = new OpDatasetNames(g);
        QueryIterator input = QueryIterPlainWrapper.create(Iter.iter(List.of(noVisibleTriplesGraphBinding)));

        // When
        OpExecutorFilteredView executor = new OpExecutorFilteredView(context);
        QueryIterator graphNames = executor.execute(op, input);
        List<Binding> results = Iter.toList(graphNames);

        // Then
        Assert.assertEquals(results.size(), 0);
        Assert.assertTrue(results.isEmpty());
    }

    private static @NonNull ExecutionContext mockContext(DatasetGraph dsg) {
        ExecutionContext context = mock(ExecutionContext.class);
        when(context.getDataset()).thenReturn(dsg);
        when(context.getContext()).thenReturn(new Context());
        return context;
    }
}
