package com.lypix66.carnetvente

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarnetTest {
    private val day = 86_400_000L

    @Test fun profitDeductsPurchaseFeesAndShipping() {
        val i = Item(purchasePrice = 10.0, soldPrice = 35.0, fees = 2.5, shippingCost = 4.0, status = Status.SOLD)
        assertEquals(18.5, i.profit!!, 0.001)
        assertNull(Item(purchasePrice = 10.0).profit)
    }

    @Test fun statsAndDormantItems() {
        val now = 100 * day
        val items = listOf(
            Item(id = 1, name = "A", purchasePrice = 5.0, soldPrice = 20.0, status = Status.SOLD, platform = "Vinted", listedDate = now - 10 * day, soldDate = now - 4 * day),
            Item(id = 2, name = "B", purchasePrice = 8.0, status = Status.LISTED, listedDate = now - 30 * day),
            Item(id = 3, name = "C", purchasePrice = 3.0, status = Status.STOCK),
        )
        val s = StatsCalculator.compute(items, staleDays = 14, now = now)
        assertEquals(15.0, s.profit, 0.001)
        assertEquals(16.0, s.invested, 0.001)
        assertEquals(11.0, s.stockValue, 0.001)
        assertEquals(6.0, s.avgDaysToSell!!, 0.001)
        assertEquals(listOf("B"), s.dormant.map { it.name })
        assertEquals("Vinted", s.byPlatform.first().first)
        assertEquals(12, s.byMonth.size)
    }

    @Test fun csvUsesSemicolonsAndQuotes() {
        val csv = CsvExport.build(listOf(Item(name = "Jean; slim", purchasePrice = 4.5, notes = "dit \"top\"")))
        assertTrue(csv.startsWith("﻿Article;Marque"))
        assertTrue(csv.contains("\"Jean; slim\""))
        assertTrue(csv.contains("4,50"))
        assertTrue(csv.contains("\"dit \"\"top\"\"\""))
    }

    @Test fun templateFilling() {
        val (title, body) = Template(name = "t", title = "{marque} {nom} taille {taille}", body = "{nom}, {etat}, {prix}")
            .fill(Item(name = "Pull", brand = "Zara", size = "M", condition = "Très bon état", listedPrice = 12.0))
        assertEquals("Zara Pull taille M", title)
        assertEquals("Pull, très bon état, 12 €", body)
    }
}
