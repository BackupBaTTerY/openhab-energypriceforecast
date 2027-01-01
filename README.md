# Energy Price Forecast EU Binding

This binding brings electricity prices and the CO2 intensity of the grid for 41 European bidding zones into openHAB.
You get a forecast up to nine days ahead.
In Germany and most neighbouring zones, Spain and Portugal, the published day-ahead prices come first.
In the other zones every price is a forecast.
With them come the cheapest hours, the hours with the least CO2 and figures on how well the forecast did lately.

The data comes from [energypriceforecast.eu](https://energypriceforecast.eu).
The binding runs on openHAB 5.0 and later.

## Supported Things

| Thing      | Description                                      |
|------------|--------------------------------------------------|
| `forecast` | Prices, CO2 and the best hours for one market.   |
| `news`     | The newest message from energypriceforecast.eu.  |

Add one `forecast` per market.
`news` is optional and has no settings.

## Configuration of `forecast`

| Name              | Type    | Description                                                                                         | Default   | Required | Advanced |
|-------------------|---------|-----------------------------------------------------------------------------------------------------|-----------|----------|----------|
| `market`          | text    | Bidding zone, see [Markets](#markets).                                                              | `DE`      | yes      | no       |
| `apiKey`          | text    | Without a key prices reach 48 hours ahead, with Private Pro up to nine days.                        | N/A       | no       | no       |
| `prices`          | text    | What the price channels contain: `spot`, `own` or `estimate`, see [Prices](#prices).                | `spot`    | no       | no       |
| `surcharge`       | decimal | For `own`: everything your bill adds per kWh, without VAT.                                          | `0`       | no       | no       |
| `vat`             | decimal | For `own`: the VAT rate in percent.                                                                 | `0`       | no       | no       |
| `postalCode`      | text    | For `estimate`: needed in Germany, optional in the Netherlands.                                     | N/A       | no       | no       |
| `changeFrom`      | text    | For `own`: the first day new amounts apply, e.g. `2027-01-01`, see [Prices](#prices).               | N/A       | no       | yes      |
| `changeSurcharge` | decimal | For `own`: the surcharge from that day on.                                                          | `0`       | no       | yes      |
| `changeVat`       | decimal | For `own`: the VAT rate from that day on.                                                           | `0`       | no       | yes      |
| `grid...`         |         | Grid charge by time of day, see [Grid Charge by Time of Day](#grid-charge-by-time-of-day).          |           | no       | yes      |
| `billingInterval` | text    | `quarter`, or `hour` if your supplier charges the average of each hour.                             | `quarter` | no       | no       |
| `windowHours`     | integer | Length of the cheapest and the greenest window in hours, 1 to 24.                                   | `4`       | no       | no       |
| `cheapestHours`   | integer | How many of the cheapest hours to pick per day, 0 for none.                                         | `6`       | no       | no       |
| `expensiveHours`  | integer | How many of the most expensive hours to pick per day, 0 for none.                                   | `0`       | no       | no       |
| `greenestHours`   | integer | How many of the hours with the least CO2 to pick per day, 0 for none.                               | `0`       | no       | no       |
| `maxWaitDays`     | integer | Charge or wait: after how many days it says to charge in any case, 2 to 9.                          | `5`       | no       | no       |
| `planBlockHours`  | integer | Hours after which a new plan starts.                                                                | `24`      | no       | yes      |
| `planStartHour`   | integer | Hour of the day at which a plan starts, local time of the market.                                   | `0`       | no       | yes      |
| `refreshInterval` | integer | Minutes between two requests, at least 15.                                                          | `30`      | no       | yes      |

CO2 is free for all days, with or without a key.

### Markets

`AT`, `BE`, `BG`, `CH`, `CZ`, `DE`, `DK1`, `DK2`, `EE`, `ES`, `FI`, `FR`, `GB`, `GR`, `HR`, `HU`, `IE`, `ITN`, `IT_CNOR`, `IT_CSUD`, `IT_SUD`, `IT_CALA`, `IT_SICI`, `IT_SARD`, `LT`, `LV`, `NL`, `NO1`, `NO2`, `NO3`, `NO4`, `NO5`, `PL`, `PT`, `RO`, `SE1`, `SE2`, `SE3`, `SE4`, `SI`, `SK`

`DE` includes Luxembourg.

### Prices

- `spot` shows the exchange price without taxes and fees.
- `own` works out your price: (exchange price + `surcharge`) x VAT. In Germany that could be `surcharge=0.1659` and `vat=19`.
- `estimate` shows an estimated household price with taxes and grid fees for `AT`, `DE`, `DK1`, `DK2`, `NL` and `NO1` to `NO5`.

The channel `price#spot` keeps the exchange price in every case.

Taxes and charges often change on New Year's Day, and the forecast reaches past it.
If you know the new amounts, enter them early: every hour from `changeFrom` on is worked out with `changeSurcharge` and `changeVat`.

### Grid Charge by Time of Day

For `own`, if your grid charge depends on the time of day.
Take these amounts out of `surcharge`, they are added to it.
All of them are per kWh and without VAT.

| Name                                                                     | Description                                                              |
|--------------------------------------------------------------------------|--------------------------------------------------------------------------|
| `gridStandard`                                                           | Rate outside the times below.                                            |
| `gridLow`, `gridLowTimes`                                                | Low rate and its times, e.g. `22:00-06:00`. Several are separated by a comma. |
| `gridPeak`, `gridPeakTimes`                                              | Peak rate and its times. Leave them out if there is none.                |
| `gridLowOnWeekends`                                                      | `true` if Saturday and Sunday cost the low rate all day.                 |
| `gridWinterFrom`, `gridWinterTo`                                         | First and last month with other rates, e.g. `11` and `3`.                |
| `gridWinterStandard`, `gridWinterLow`, `gridWinterPeak`                  | The rates in those months.                                               |

Times are the local time of the market, on the quarter hour.
Public holidays count as ordinary days.
Prices, windows and plans all include the charge, so a cheap night rate can make other hours the best ones.

```java
Thing energypriceforecast:forecast:home [ market="DE", prices="own", surcharge=0.05, vat=19, gridStandard=0.08, gridLow=0.01, gridLowTimes="22:00-06:00", gridPeak=0.13, gridPeakTimes="17:15-20:45" ]
```

## Channels of `forecast`

### Group `price`

| Channel             | Type               | Description                                                                                 |
|---------------------|--------------------|---------------------------------------------------------------------------------------------|
| `current`           | Number:EnergyPrice | Price for now, and the series of all hours ahead.                                           |
| `low`               | Number:EnergyPrice | Lower end of the price range, as a series.                                                  |
| `high`              | Number:EnergyPrice | Upper end of the price range, as a series.                                                  |
| `spot`              | Number:EnergyPrice | Exchange price, as a series.                                                                |
| `forecast`          | Switch             | ON for hours whose price is a forecast, as a series.                                        |
| `spike-possible`    | Switch             | ON if a price spike is possible in the hours ahead. Undefined in markets without this hint. |
| `published-until`   | DateTime           | End of the last published price.                                                            |
| `forecast-until`    | DateTime           | End of the price series.                                                                    |
| `published-missing` | Switch             | ON if the current price is a forecast because the published one is missing. (advanced)      |
| `event`             | trigger            | `DAY_AHEAD_AVAILABLE` when new published prices are there. (advanced)                       |

80 % of the real prices are meant to lie between `low` and `high`.
Single price spikes can lie far above.
For a published price both are the price itself.

### Group `co2`

| Channel   | Type                     | Description                                           |
|-----------|--------------------------|-------------------------------------------------------|
| `current` | Number:EmissionIntensity | CO2 of the grid for now, and the series of all hours. |

### Groups `cheapest-window` and `greenest-window`

The best stretch without a break, for appliances that cannot pause.
It is the one of today until it is over, then the one of tomorrow.

| Channel     | Type                                         | Description                                 |
|-------------|----------------------------------------------|---------------------------------------------|
| `active`    | Switch                                       | ON while the window lasts.                  |
| `start`     | DateTime                                     | Start of the window.                        |
| `end`       | DateTime                                     | End of the window.                          |
| `average`   | Number:EnergyPrice, Number:EmissionIntensity | Average price or CO2 in the window.         |
| `remaining` | Number:Time                                  | How long it still lasts, 0 while it is off. |

### Groups `cheapest-hours`, `expensive-hours` and `greenest-hours`

The best single hours of a day, for everything that may pause: a boiler, a car, a heat pump.

| Channel      | Type                                         | Description                                                                            |
|--------------|----------------------------------------------|----------------------------------------------------------------------------------------|
| `active`     | Switch                                       | ON during each of the planned hours.                                                   |
| `next-start` | DateTime                                     | When the next planned hour begins.                                                     |
| `average`    | Number:EnergyPrice, Number:EmissionIntensity | Average of the planned hours.                                                          |
| `saving`     | Number:Dimensionless                         | How far the planned hours lie below the day's average. Negative for `expensive-hours`. |

The plan stays put while the forecast changes, so a device gets the number of hours you asked for.
Once all prices of the day are published, the hours still to come are picked once more.
The plan survives a restart of openHAB.

### Group `charge-or-wait`

Should the car charge in the next 24 hours, or is a cheaper window worth waiting for?
It compares windows of `windowHours` hours.
How sure that is comes from a year of forecasts checked against the real prices.

| Channel     | Type                 | Description                                                                                          |
|-------------|----------------------|------------------------------------------------------------------------------------------------------|
| `advice`    | String               | `CHARGE_SOON` or `WAIT`.                                                                             |
| `active`    | Switch               | ON while the advice is to charge and its window lasts.                                               |
| `start`     | DateTime             | Start of the window it names.                                                                        |
| `end`       | DateTime             | End of that window.                                                                                  |
| `average`   | Number:EnergyPrice   | Average price in that window.                                                                        |
| `certainty` | Number:Dimensionless | In how many similar cases waiting was cheaper in the end.                                            |
| `saving`    | Number:EnergyPrice   | What waiting brought per kWh on average in similar cases. That is less than the forecast promises.   |
| `deadline`  | DateTime             | When the waiting ends at the latest.                                                                 |
| `reason`    | String               | Why it says to charge: `CHEAPER_NOW`, `NOT_SURE_ENOUGH`, `DEADLINE` or `ADVICE_KEPT`. (advanced)     |

An advice to charge stays until its window is over, so a charger is not switched off half-way.
The binding does not know whether the car is full. After the window it starts to compare again.
All channels are undefined while the server sends no figures for it.

### Group `combined`

| Channel | Type                 | Description                                                                                   |
|---------|----------------------|-----------------------------------------------------------------------------------------------|
| `score` | Number:Dimensionless | Share of the next 24 hours that are worse than now, price and CO2 together. 100 % is best.    |

### Group `quality`

Measured on the exchange price over the last 30 days.

| Channel          | Type                 | Description                                                  |
|------------------|----------------------|--------------------------------------------------------------|
| `mean-error`     | Number:EnergyPrice   | Average error per hour.                                      |
| `tomorrow-error` | Number:EnergyPrice   | Average error per hour for the first forecast day.           |
| `cheaper-day`    | Number:Dimensionless | How often the forecast named the cheaper of two days.        |

## Channels of `news`

The newest message from energypriceforecast.eu, such as new markets or outages, in the language of openHAB.
It is checked every three hours.

| Channel   | Type     | Description          |
|-----------|----------|----------------------|
| `title`   | String   | Title                |
| `summary` | String   | Text in a few lines. |
| `date`    | DateTime | Day of the message.  |
| `link`    | String   | Where to read more.  |

## Rule Actions

Ask for the best time to run something that takes a certain time and has to be done by then.

| Action                                              | Returns                                         |
|-----------------------------------------------------|-------------------------------------------------|
| `cheapestPeriod(earliestStart, latestEnd, duration)` | Map with `start`, `end` (Instant) and `average` |
| `greenestPeriod(earliestStart, latestEnd, duration)` | Map with `start`, `end` (Instant) and `average` |
| `getPrices()`                                       | Map with the price of every slot by its start   |

The map is empty if the forecast does not cover the time asked for.

## Currency

Prices come in the currency of the market.
openHAB only knows one currency by itself, and out of the box none is set, so prices show up as `DEF/kWh`.
Set yours under _Settings - Unit Settings_, or in `services/runtime.cfg`:

```ini
org.openhab.units:currencyProvider=org.openhab.core.internal.library.unit.FixedCurrencyProvider
org.openhab.units:fixedBaseCurrency=EUR
```

If a market uses another currency than the one set there, the binding sends the bare number, and openHAB shows it with its own currency.

## Storing the Series

openHAB needs a persistence service that can store future values, for charts and for rules that look ahead.
The add-on _InMemory Persistence_ is enough: the binding sends the whole series again after every restart.
Nine days of quarter hours are more than the 512 values it keeps by default, so raise the limit.

`services/inmemory.cfg`:

```ini
org.openhab.inmemory:maxEntries=2000
```

`persistence/inmemory.persist`:

```java
Strategies { }
Items { Price, Price_Low, Price_High, CO2 : strategy = forecast, everyChange }
```

## Full Example

`energypriceforecast.things`:

```java
Thing energypriceforecast:forecast:home "Electricity Price" [ market="DE", prices="own", surcharge=0.1659, vat=19 ]
Thing energypriceforecast:news:news "News"
```

`energypriceforecast.items`:

```java
Number:EnergyPrice Price "Price [%.4f %unit%]" { channel="energypriceforecast:forecast:home:price#current" }
Number:EnergyPrice Price_Low "Low [%.4f %unit%]" { channel="energypriceforecast:forecast:home:price#low" }
Number:EnergyPrice Price_High "High [%.4f %unit%]" { channel="energypriceforecast:forecast:home:price#high" }
Number:EmissionIntensity CO2 "CO2 [%.0f %unit%]" { channel="energypriceforecast:forecast:home:co2#current" }
Switch Boiler_Hours "Cheapest Hours" { channel="energypriceforecast:forecast:home:cheapest-hours#active" }
String Charge_Advice "Charge or Wait" { channel="energypriceforecast:forecast:home:charge-or-wait#advice" }
String News "News" { channel="energypriceforecast:news:news:title" }
```

`energypriceforecast.rules`:

```java
import java.time.Duration

rule "Heat water in the cheapest hours"
when
    Item Boiler_Hours changed
then
    if (newState != UNDEF) Boiler.sendCommand(newState.toString)
end

rule "Dishwasher until seven in the morning"
when
    Item Dishwasher_Ready changed to ON
then
    val forecast = getActions("energypriceforecast", "energypriceforecast:forecast:home")
    val best = forecast.cheapestPeriod(now.toInstant, now.plusDays(1).withHour(7).toInstant, Duration.ofHours(3))
    if (best.get("start") !== null) Dishwasher_Start.postUpdate(new DateTimeType(best.get("start").toString))
end
```

### Chart

Create a chart page and paste this into its _Code_ tab.

```yaml
config:
  label: Electricity Price
  period: 9D
  future: true
  sidebar: true
slots:
  grid:
    - component: oh-chart-grid
      config:
        containLabel: true
  xAxis:
    - component: oh-time-axis
      config:
        gridIndex: 0
  yAxis:
    - component: oh-value-axis
      config:
        gridIndex: 0
  tooltip:
    - component: oh-chart-tooltip
      config:
        confine: true
        smartFormatter: true
  legend:
    - component: oh-chart-legend
      config:
        bottom: 3
  series:
    - component: oh-time-series
      config:
        name: High
        item: Price_High
        service: inmemory
        type: line
        color: "#93c5fd"
        noItemState: true
        showSymbol: false
    - component: oh-time-series
      config:
        name: Low
        item: Price_Low
        service: inmemory
        type: line
        color: "#93c5fd"
        noItemState: true
        showSymbol: false
    - component: oh-time-series
      config:
        name: Price
        item: Price
        service: inmemory
        type: line
        color: "#2563eb"
        noItemState: true
        showSymbol: false
```

## Sources

The published prices come from official sources, for example SMARD.de of the German Bundesnetzagentur (CC BY 4.0).
The property `publishedPricesFrom` of the Thing names the source for your market.
Please keep it visible if you publish the prices.
Forecasts come from energypriceforecast.eu and can still change.
